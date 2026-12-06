"""手机端聊天回合缓冲：把「生成」和「SSE 连接」解耦。

以前的写法是 `chat_send` 的 SSE 生成器直接消费 Agent 流，连接一断
（手机锁屏、切网络、退回首页导致页面销毁）就把生成任务 cancel 掉，
用户回到聊天页只看到自己那条消息，回复凭空消失。

这里把每次生成放进 SessionRun：
- 事件按 seq 缓存，Agent 任务独立跑，不随连接生死；
- SSE 连接只是「订阅者」，断开仅取消订阅；
- 手机端可用 GET /chat/stream?session_id=&after=N 重新接上并补齐漏掉的事件。

生成结束后缓冲保留 KEEP_SECONDS，供迟到的重连补拉。
"""
from __future__ import annotations

import asyncio
import time
from typing import Any, AsyncIterator, Callable, Dict, List, Optional

Event = Dict[str, Any]

KEEP_SECONDS = 600      # 生成结束后保留多久，供补拉
MAX_EVENTS = 4000       # 单回合事件上限，超出丢最旧（只影响补拉完整度）

_END = object()         # 订阅队列里的结束哨兵


class SessionRun:
    """一次用户回合的生成任务 + 事件缓冲。"""

    def __init__(self, session_id: str, agen, on_event: Optional[Callable[[Event], None]] = None):
        self.session_id = session_id
        self._agen = agen
        self._on_event = on_event
        self.events: List[Event] = []
        self.seq = 0
        self.done = False
        self.finished_at = 0.0
        self.started_at = time.time()
        self._subs: List[asyncio.Queue] = []
        self.task: Optional[asyncio.Task] = None

    @property
    def running(self) -> bool:
        return self.task is not None and not self.task.done()

    def start(self) -> "SessionRun":
        self.task = asyncio.ensure_future(self._drive())
        return self

    # ── 生产端 ────────────────────────────────────────────────
    async def _drive(self) -> None:
        try:
            async for ev in self._agen:
                if not isinstance(ev, dict):
                    ev = {"type": "message", "data": ev}
                self._append(ev)
        except asyncio.CancelledError:
            self._append({"type": "cancelled"})
            raise
        except Exception as exc:
            self._append({"type": "error", "message": str(exc)})
        finally:
            self.done = True
            self.finished_at = time.time()
            for q in list(self._subs):
                try:
                    q.put_nowait(_END)
                except Exception:
                    pass
            self._subs.clear()

    def _append(self, ev: Event) -> None:
        self.seq += 1
        ev["seq"] = self.seq
        ev["session_id"] = self.session_id
        self.events.append(ev)
        if len(self.events) > MAX_EVENTS:
            del self.events[: len(self.events) - MAX_EVENTS]
        if self._on_event is not None:
            try:
                self._on_event(ev)
            except Exception:
                pass
        for q in list(self._subs):
            try:
                q.put_nowait(ev)
            except Exception:
                pass

    # ── 消费端 ────────────────────────────────────────────────
    async def attach(self, after: int = 0) -> AsyncIterator[Event]:
        """从 seq > after 开始回放，然后跟随实时事件；生成结束即返回。"""
        queue: asyncio.Queue = asyncio.Queue()
        self._subs.append(queue)
        last = int(after or 0)
        try:
            while True:
                for ev in [e for e in list(self.events) if int(e.get("seq") or 0) > last]:
                    last = int(ev.get("seq") or 0)
                    yield ev
                if self.done:
                    return
                await queue.get()
        finally:
            try:
                self._subs.remove(queue)
            except ValueError:
                pass


class RunRegistry:
    """按会话保存当前回合；同一会话只允许一个生成。"""

    def __init__(self) -> None:
        self._runs: Dict[str, SessionRun] = {}

    def start(self, session_id: str, agen, on_event: Optional[Callable[[Event], None]] = None) -> SessionRun:
        self.cancel(session_id)
        run = SessionRun(session_id, agen, on_event).start()
        self._runs[session_id] = run
        return run

    def get(self, session_id: str) -> Optional[SessionRun]:
        run = self._runs.get(session_id)
        if not run:
            return None
        if run.done and time.time() - run.finished_at > KEEP_SECONDS:
            self._runs.pop(session_id, None)
            return None
        return run

    def cancel(self, session_id: str) -> bool:
        run = self._runs.get(session_id)
        if run and run.running:
            run.task.cancel()
            return True
        return False


runs = RunRegistry()

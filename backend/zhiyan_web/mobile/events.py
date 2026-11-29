# -*- coding: utf-8 -*-
"""移动端事件总线：把「任务完成 / 异常 / 更新可用 / 待审批」推给手机的 WebSocket。

只做进程内广播，不持久化；手机断线重连后靠 /status 与历史接口补齐。
"""
from __future__ import annotations

import asyncio
import time
from typing import Any, Dict, Set


class EventBus:
    def __init__(self) -> None:
        self._subs: Set[asyncio.Queue] = set()

    def subscribe(self, maxsize: int = 100) -> asyncio.Queue:
        q: asyncio.Queue = asyncio.Queue(maxsize=maxsize)
        self._subs.add(q)
        return q

    def unsubscribe(self, q: asyncio.Queue) -> None:
        self._subs.discard(q)

    @property
    def subscriber_count(self) -> int:
        return len(self._subs)

    def publish(self, event: Dict[str, Any]) -> None:
        """广播事件；队列满的订阅者直接丢最旧的一条，绝不阻塞调用方。"""
        payload = {"ts": time.time(), **event}
        for q in list(self._subs):
            try:
                q.put_nowait(payload)
            except asyncio.QueueFull:
                try:
                    q.get_nowait()
                    q.put_nowait(payload)
                except Exception:
                    pass


bus = EventBus()


def publish(kind: str, **fields: Any) -> None:
    bus.publish({"type": kind, **fields})

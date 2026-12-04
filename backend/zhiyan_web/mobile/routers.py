# -*- coding: utf-8 -*-
"""移动端 API：/api/mobile/*

鉴权：除 /pair 与 /pair/code 外，全部要求 `Authorization: Bearer <token>`。
设计目标：给 Android 原生客户端用，返回结构化 JSON / SSE / WebSocket，不复用网页那套 HTML。
"""
from __future__ import annotations

import asyncio
import json
import time
from datetime import datetime
from typing import Any, Dict, Optional

from fastapi import APIRouter, Depends, Header, HTTPException, Query, Request, WebSocket, WebSocketDisconnect
from fastapi.responses import StreamingResponse

from .auth import get_store
from .events import bus, publish

router = APIRouter(prefix="/api/mobile", tags=["mobile"])

MAX_TEXT = 8000

# 当前正在生成的 Agent 任务（按 session_id），供 /chat/interrupt 精确取消
_active_runs: Dict[str, asyncio.Task] = {}


async def _pump(agen, queue: asyncio.Queue) -> None:
    """把 Agent 异步流泵进队列；被取消时给消费者放一个哨兵。"""
    try:
        async for event in agen:
            await queue.put(event)
    except asyncio.CancelledError:
        raise
    except Exception as exc:  # 异常也转成事件，客户端能看到原因
        await queue.put({"type": "error", "message": str(exc)})
    finally:
        try:
            queue.put_nowait(None)
        except Exception:
            pass


# ── 鉴权 ────────────────────────────────────────────────────────────
async def require_device(authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=401, detail="缺少设备 token")
    token = authorization.split(" ", 1)[1].strip()
    device = get_store().verify_token(token)
    if not device:
        raise HTTPException(status_code=401, detail="token 无效或已撤销")
    get_store().touch(device["device_id"])
    return device


def _client_is_local(request: Request) -> bool:
    host = (request.client.host if request.client else "") or ""
    return host in ("127.0.0.1", "::1", "localhost")


# ── 配对 ────────────────────────────────────────────────────────────
def _lan_ip() -> str:
    """尽力取本机局域网 IP；取不到就用 127.0.0.1。"""
    import socket as _socket

    for target in ("8.8.8.8", "1.1.1.1", "223.5.5.5"):
        try:
            with _socket.socket(_socket.AF_INET, _socket.SOCK_DGRAM) as s:
                s.connect((target, 80))
                ip = s.getsockname()[0]
                if ip and not ip.startswith("127."):
                    return ip
        except Exception:
            continue
    try:
        return _socket.gethostbyname(_socket.gethostname())
    except Exception:
        return "127.0.0.1"


@router.post("/pair/code")
async def create_pair_code(request: Request):
    """电脑端生成一次性配对码（只允许本机调用，手机不能自己给自己发码）。"""
    if not _client_is_local(request):
        raise HTTPException(status_code=403, detail="只允许本机生成配对码")
    result = get_store().new_pair_code()
    port = 58370
    try:
        port = int(request.url.port or 58370)
    except Exception:
        pass
    lan = _lan_ip()
    return {
        "status": "success",
        **result,
        "host": lan,
        "port": port,
        "qr": f"furina://pair?host={lan}&port={port}&code={result['code']}",
        "tips": "手机与电脑同一 Wi-Fi 即可；跨网络请用 Tailscale 的 100.x 地址手动填。",
    }


# ── 本机管理接口（给电脑端设置页用，不需要设备 token） ─────────
@router.get("/devices/admin")
async def admin_devices(request: Request):
    if not _client_is_local(request):
        raise HTTPException(status_code=403, detail="只允许本机查看")
    return {"status": "success", "items": get_store().list_devices()}


@router.delete("/devices/admin/{device_id}")
async def admin_revoke(request: Request, device_id: str):
    if not _client_is_local(request):
        raise HTTPException(status_code=403, detail="只允许本机操作")
    if not get_store().revoke(device_id):
        raise HTTPException(status_code=404, detail="设备不存在")
    return {"status": "success", "revoked": device_id}


@router.get("/ping")
async def ping():
    """手机填地址时先探活：不需要 token，只回主机名与版本。"""
    import socket

    return {
        "status": "ok",
        "app": "Furina Agent",
        "host": socket.gethostname(),
        "edition": "mobile-api",
    }


@router.post("/pair")
async def pair(payload: Dict[str, Any]):
    """手机扫码后提交配对码，换取设备 token。"""
    code = str(payload.get("code") or "").strip()
    device_id = str(payload.get("device_id") or "").strip()
    device_name = str(payload.get("device_name") or "Android 手机").strip()[:64]
    if not code or not device_id:
        raise HTTPException(status_code=400, detail="code 与 device_id 必填")
    if not get_store().consume_pair_code(code):
        raise HTTPException(status_code=403, detail="配对码无效或已过期")
    get_store().register_device(device_id, device_name)
    token = get_store().issue_token(device_id)
    publish("device.paired", device_id=device_id, name=device_name)
    return {"status": "success", **token, "device_id": device_id}


@router.get("/devices")
async def list_devices(_: Dict[str, Any] = Depends(require_device)):
    return {"status": "success", "devices": get_store().list_devices()}


@router.delete("/devices/{device_id}")
async def revoke_device(device_id: str, _: Dict[str, Any] = Depends(require_device)):
    ok = get_store().revoke(device_id)
    if not ok:
        raise HTTPException(status_code=404, detail="设备不存在")
    return {"status": "success", "revoked": device_id}


# ── 状态 ────────────────────────────────────────────────────────────
@router.get("/status")
async def mobile_status(device: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.core import chat_manager
    from zhiyan_web.config import get_settings

    settings = get_settings()
    provider = getattr(chat_manager, "_provider", None) if chat_manager else None
    bgi_state = ""
    try:
        from zhiyan_web.bettergi.service import get_bettergi_manager

        bgi_state = get_bettergi_manager().get_status().get("state", "")
    except Exception:
        pass
    return {
        "status": "success",
        "server": {
            "version": "1.0.0",
            "model": settings.get("model", ""),
            "provider": getattr(provider, "name", "") if provider else "",
            "bettergi_state": bgi_state,
            "events_subscribers": bus.subscriber_count,
        },
        "device": {"device_id": device["device_id"], "name": device.get("name", "")},
        "time": datetime.now().isoformat(),
    }


# ── 会话 ────────────────────────────────────────────────────────────
@router.get("/sessions")
async def list_sessions(
    cursor: int = Query(default=0, ge=0),
    limit: int = Query(default=20, ge=1, le=100),
    _: Dict[str, Any] = Depends(require_device),
):
    from zhiyan_web.core import chat_manager

    items = chat_manager.get_conversations_list() if chat_manager else []
    page = items[cursor: cursor + limit]
    return {
        "status": "success",
        "items": page,
        "next_cursor": cursor + len(page) if cursor + len(page) < len(items) else None,
        "total": len(items),
    }


@router.post("/sessions")
async def create_session(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.core import chat_manager

    title = str(payload.get("title") or "").strip()[:60]
    conv = chat_manager.create_conversation(title=title)
    return {"status": "success", "session": {"id": conv.id, "title": conv.title}}


@router.delete("/sessions/{session_id}")
async def delete_session(session_id: str, _: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.core import chat_manager

    ok = chat_manager.delete_conversation(session_id)
    if not ok:
        raise HTTPException(status_code=404, detail="会话不存在")
    return {"status": "success", "deleted": session_id}


@router.get("/sessions/{session_id}/messages")
async def session_messages(
    session_id: str,
    before: Optional[str] = Query(default=None),
    limit: int = Query(default=50, ge=1, le=200),
    _: Dict[str, Any] = Depends(require_device),
):
    from zhiyan_web.core import chat_manager

    messages = chat_manager.get_display_messages(session_id) if chat_manager else []
    if before:
        # before 传消息 time 字符串：返回该时间之前的消息
        messages = [m for m in messages if str(m.get("time") or "") < before]
    page = messages[-limit:]
    return {"status": "success", "items": page, "has_more": len(messages) > len(page)}


# ── 聊天（SSE） ─────────────────────────────────────────────────────
@router.post("/chat/send")
async def chat_send(payload: Dict[str, Any], device: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.core import chat_manager

    text = str(payload.get("text") or "").strip()
    session_id = str(payload.get("session_id") or "").strip()
    if not text:
        raise HTTPException(status_code=400, detail="text 必填")
    if len(text) > MAX_TEXT:
        raise HTTPException(status_code=413, detail=f"消息太长（上限 {MAX_TEXT} 字）")
    if not session_id:
        conv = chat_manager.create_conversation()
        session_id = conv.id
    else:
        # 不存在就 404，避免手机端静默落到默认会话
        existing = {c["id"] for c in chat_manager.get_conversations_list()}
        if session_id not in existing and session_id != getattr(chat_manager, "_default_conversation_id", None):
            raise HTTPException(status_code=404, detail="会话不存在")

    queue: asyncio.Queue = asyncio.Queue()
    pump = asyncio.create_task(_pump(chat_manager.chat_with_tools_stream(text, conv_id=session_id), queue))
    _active_runs[session_id] = pump

    async def event_generator():
        seq = 0
        full = ""
        try:
            while True:
                event = await queue.get()
                if event is None:
                    break
                seq += 1
                event_type = event.get("type", "message")
                event["seq"] = seq
                event["session_id"] = session_id
                # 需要手机端弹通知的事件同步广播一份
                if event_type in ("approval_request", "question"):
                    publish("approval.requested", session_id=session_id, title="需要授权", body=str(event.get("text") or event.get("message") or "")[:120])
                yield f"id: {seq}\nevent: {event_type}\ndata: {json.dumps(event, ensure_ascii=False)}\n\n"
                if event_type == "chunk":
                    full += str(event.get("text") or "")
                elif event_type == "done":
                    publish("chat.done", session_id=session_id, title="回复完成", body=full[:80])
        except asyncio.CancelledError:
            publish("chat.cancelled", session_id=session_id, title="生成已停止", body="")
            raise
        except Exception as exc:  # 把异常也变成一条 SSE，手机端好展示
            yield f"event: error\ndata: {json.dumps({'type': 'error', 'message': str(exc), 'session_id': session_id}, ensure_ascii=False)}\n\n"
        finally:
            _active_runs.pop(session_id, None)
            if not pump.done():
                pump.cancel()

    return StreamingResponse(
        event_generator(),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "Connection": "keep-alive", "X-Accel-Buffering": "no"},
    )


@router.post("/approvals/{approval_id}")
async def decide_approval(approval_id: str, payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    """手机端批准/拒绝被挂起的工具调用。"""
    from zhiyan_web.core.llm import approval_broker

    decision = str(payload.get("decision") or "").lower()
    allow = decision in ("allow", "allow_once", "approve")
    ok = approval_broker.decide(approval_id, "allow" if allow else "deny")
    if not ok:
        raise HTTPException(status_code=404, detail="审批已失效或已被处理")
    return {"status": "success", "id": approval_id, "decision": "allow" if allow else "deny"}


@router.post("/chat/interrupt")
async def chat_interrupt(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    """打断当前生成（用于「立即发送」）。"""
    session_id = str(payload.get("session_id") or "").strip()
    if not session_id:
        raise HTTPException(status_code=400, detail="session_id 必填")
    task = _active_runs.get(session_id)
    if not task or task.done():
        return {"status": "success", "interrupted": False, "note": "当前没有进行中的生成"}
    task.cancel()
    return {"status": "success", "interrupted": True, "session_id": session_id}


@router.post("/chat/stop")
async def chat_stop(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    """停止生成：客户端关闭 SSE 连接即可；这里回执给 UI 一个明确结果。"""
    return {"status": "success", "note": "close the SSE connection to cancel"}


# ── 事件推送（WebSocket） ───────────────────────────────────────────
@router.websocket("/events")
async def events_ws(ws: WebSocket, token: str = Query(default="")):
    device = get_store().verify_token(token)
    if not device:
        await ws.close(code=4401)
        return
    await ws.accept()
    queue = bus.subscribe()
    try:
        await ws.send_text(json.dumps({"type": "hello", "device_id": device["device_id"], "ts": time.time()}, ensure_ascii=False))

        async def pump() -> None:
            while True:
                event = await queue.get()
                await ws.send_text(json.dumps(event, ensure_ascii=False))

        pump_task = asyncio.create_task(pump())
        try:
            while True:
                raw = await ws.receive_text()
                if raw in ("ping", '{"type":"ping"}'):
                    await ws.send_text('{"type":"pong"}')
        finally:
            pump_task.cancel()
    except WebSocketDisconnect:
        pass
    except Exception:
        pass
    finally:
        bus.unsubscribe(queue)

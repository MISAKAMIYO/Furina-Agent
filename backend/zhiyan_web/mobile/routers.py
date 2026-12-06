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
from .runs import runs

router = APIRouter(prefix="/api/mobile", tags=["mobile"])

MAX_TEXT = 8000


async def _sse(events) -> Any:
    """把事件流转成 SSE 文本；id 用 seq，方便客户端续传。"""
    async for ev in events:
        seq = int(ev.get("seq") or 0)
        etype = str(ev.get("type") or "message")
        yield f"id: {seq}\nevent: {etype}\ndata: {json.dumps(ev, ensure_ascii=False)}\n\n"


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


@router.post("/token/refresh")
async def refresh_token(device: Dict[str, Any] = Depends(require_device)):
    """用现有 token 换一张新的（长期有效）。

    手机端启动时静默调用，避免 token 到期后被迫重新配对；
    设备被撤销时 require_device 直接 401，不会再发新 token。
    """
    token = get_store().issue_token(device["device_id"])
    return {"status": "success", **token, "device_id": device["device_id"]}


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
        # 不存在就 404，避免手机端静默落到默认会话。
        # 注意：这里必须查内存注册表，不能用 get_conversations_list()——
        # 后者会过滤掉「新建但还没说话」的空白会话，导致手机端
        # 「新建会话 → 发第一条消息」被误判为 404。
        if not chat_manager.conversation_exists(session_id):
            raise HTTPException(status_code=404, detail="会话不存在")

    # 生成任务独立于本次连接运行：手机端断开（锁屏 / 切网络 / 退回首页）
    # 不再取消生成本身，重新进入时用 /chat/stream?after=N 接上即可。
    done_text = {"full": ""}

    def _on_event(ev: Dict[str, Any]) -> None:
        event_type = str(ev.get("type") or "message")
        # 需要手机端弹通知的事件同步广播一份
        if event_type == "approval_request":
            body = " · ".join(
                b for b in (str(ev.get("tool") or ""), str(ev.get("target") or "")) if b
            ) or str(ev.get("detail") or "")[:120]
            publish(
                "approval.requested",
                session_id=session_id,
                approval_id=str(ev.get("id") or ""),
                title="需要授权",
                body=body[:120],
            )
        elif event_type == "question":
            publish(
                "approval.requested",
                session_id=session_id,
                title="需要确认",
                body=str(ev.get("text") or ev.get("message") or "")[:120],
            )
        elif event_type == "chunk":
            done_text["full"] += str(ev.get("text") or "")
        elif event_type == "done":
            publish("chat.done", session_id=session_id, title="回复完成", body=done_text["full"][:80])

    run = runs.start(
        session_id,
        chat_manager.chat_with_tools_stream(text, conv_id=session_id),
        _on_event,
    )
    return StreamingResponse(
        _sse(run.attach(0)),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "Connection": "keep-alive", "X-Accel-Buffering": "no"},
    )


@router.get("/chat/stream")
async def chat_stream(
    session_id: str = Query(default=""),
    after: int = Query(default=0, ge=0),
    _: Dict[str, Any] = Depends(require_device),
):
    """接上仍在进行的生成（含补发 seq > after 的事件）。

    手机端重进聊天页、或 SSE 断线后调用；没有可续传的回合时返回 404，
    客户端退回「拉历史消息」即可。
    """
    run = runs.get(session_id) if session_id else None
    if not run:
        raise HTTPException(status_code=404, detail="没有可续传的生成")
    return StreamingResponse(
        _sse(run.attach(after)),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "Connection": "keep-alive", "X-Accel-Buffering": "no"},
    )


@router.get("/chat/run")
async def chat_run_state(session_id: str = Query(default=""), _: Dict[str, Any] = Depends(require_device)):
    """查询会话是否有进行中的生成，以及事件游标。"""
    run = runs.get(session_id) if session_id else None
    return {
        "status": "success",
        "running": bool(run and run.running),
        "last_seq": int(run.seq) if run else 0,
    }


@router.get("/approvals")
async def list_pending_approvals(
    session_id: str = Query(default=""),
    _: Dict[str, Any] = Depends(require_device),
):
    """列出仍挂起的审批请求。

    手机端在「重进聊天页 / 点击审批通知」时调用，用它恢复被 UI 丢失的审批卡；
    session_id 为空则返回全部会话的待审批。
    """
    from zhiyan_web.core.llm import approval_broker

    return {"status": "success", "items": approval_broker.pending_requests(session_id)}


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
    task = runs.get(session_id)
    if not task or not task.running:
        return {"status": "success", "interrupted": False, "note": "当前没有进行中的生成"}
    runs.cancel(session_id)
    return {"status": "success", "interrupted": True, "session_id": session_id}


@router.post("/chat/stop")
async def chat_stop(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    """停止生成：需要显式调用；仅关闭 SSE 连接不会中断生成（便于重连续传）。"""
    session_id = str(payload.get("session_id") or "").strip()
    stopped = runs.cancel(session_id) if session_id else False
    return {"status": "success", "stopped": stopped}


# ── 音乐播放器遥控 ──────────────────────────────────────────────────
@router.get("/music/state")
async def music_state(_: Dict[str, Any] = Depends(require_device)):
    """读取电脑端音乐页上报的播放状态（标题 / 歌手 / 进度 / 当前歌词行等）。"""
    from zhiyan_web.music.routers import music as music_api

    return await music_api.get_now_playing()


@router.post("/music/command")
async def music_command(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    """下发播放控制：play / pause / toggle / next / prev / seek / volume / mode / fav。"""
    from zhiyan_web.music.routers import music as music_api

    return await music_api.push_music_command(payload)


@router.get("/music/cover")
async def music_cover(path: str = Query(default=""), _: Dict[str, Any] = Depends(require_device)):
    """封面代理：/api/music/cover/xxx 只允许本机访问，手机带 token 从这里取图。"""
    import os as _os

    from fastapi.responses import FileResponse

    from zhiyan_web.config.settings import COVERS_DIR

    name = _os.path.basename((path or "").strip())
    if not name:
        raise HTTPException(status_code=400, detail="path 必填")
    full = _os.path.join(COVERS_DIR, name)
    if not _os.path.isfile(full):
        raise HTTPException(status_code=404, detail="封面不存在")
    return FileResponse(full)


@router.get("/music/playlist")
async def music_playlist(_: Dict[str, Any] = Depends(require_device)):
    """电脑端曲库，供手机本地播放。"""
    from zhiyan_web.music.routers.music import playlist_manager

    items = [
        {
            "filename": song.get("filename", ""),
            "title": song.get("title", ""),
            "artist": song.get("artist", ""),
            "cover": song.get("cover") or "",
            "has_lyrics": bool(song.get("has_lyrics")),
        }
        for song in playlist_manager.get_songs()
    ]
    return {"status": "success", "items": items, "count": len(items)}


# ── 五子棋 ──────────────────────────────────────────────────────────
@router.post("/gomoku/new")
async def gomoku_new(_: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.gomoku.services.gomoku_service import USER_ID, create_new_game

    return create_new_game(USER_ID)


@router.post("/gomoku/move")
async def gomoku_move(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.gomoku.services.gomoku_service import USER_ID, make_move

    game_id = str(payload.get("game_id") or "").strip()
    if not game_id:
        raise HTTPException(status_code=400, detail="game_id 必填")
    try:
        row = int(payload.get("row"))
        col = int(payload.get("col"))
    except (TypeError, ValueError):
        raise HTTPException(status_code=400, detail="row / col 必须是数字")
    return make_move(game_id, USER_ID, row, col)


@router.get("/gomoku/status/{game_id}")
async def gomoku_status(game_id: str, _: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.gomoku.services.gomoku_service import get_game_status

    return get_game_status(game_id)


# ── 记忆 / 知识库 ───────────────────────────────────────────────────
@router.get("/memory/list")
async def memory_list(
    layer: str = Query(default=""),
    limit: int = Query(default=200, ge=1, le=500),
    _: Dict[str, Any] = Depends(require_device),
):
    from zhiyan_web.memory.routers.memory import list_memories

    return await list_memories(layer=layer, limit=limit)


@router.post("/memory/search")
async def memory_search(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.memory.routers.memory import SearchRequest, search_memories

    return await search_memories(SearchRequest(query=str(payload.get("query") or "")))


@router.get("/knowledge/list")
async def knowledge_list(_: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.knowledge.routers.knowledge import list_knowledge

    return await list_knowledge()


@router.post("/knowledge/search")
async def knowledge_search(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.knowledge.routers.knowledge import SearchRequest, search_knowledge

    return await search_knowledge(SearchRequest(query=str(payload.get("query") or "")))


# ── 聊天记录搜索 ────────────────────────────────────────────────────
@router.get("/chat/search")
async def chat_search(
    q: str = Query(default=""),
    session_id: str = Query(default=""),
    limit: int = Query(default=60, ge=1, le=200),
    _: Dict[str, Any] = Depends(require_device),
):
    """按关键字搜索聊天记录；传 session_id 则只搜这个会话。"""
    from zhiyan_web.core import chat_manager

    keyword = (q or "").strip().lower()
    if not keyword or not chat_manager:
        return {"status": "success", "items": []}

    conversations = (
        [{"id": session_id, "title": ""}]
        if session_id
        else chat_manager.get_conversations_list()
    )
    hits: list = []
    for conv in conversations:
        cid = str(conv.get("id") or "")
        if not cid:
            continue
        try:
            messages = chat_manager.get_display_messages(cid)
        except Exception:
            continue
        for msg in messages:
            content = str(msg.get("content") or "")
            if keyword not in content.lower():
                continue
            hits.append(
                {
                    "session_id": cid,
                    "title": conv.get("title") or "对话",
                    "role": msg.get("role") or "",
                    "content": content[:300],
                    "time": msg.get("time") or "",
                }
            )
            if len(hits) >= limit:
                return {"status": "success", "items": hits}
    return {"status": "success", "items": hits}


# ── 电脑状态与截屏 ──────────────────────────────────────────────────
@router.get("/computer/info")
async def computer_info(_: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.computer.services.executor import get_executor

    return await get_executor().execute("get_system_info", {}, user_id="mobile")


@router.get("/computer/processes")
async def computer_processes(_: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.computer.services.executor import get_executor

    return await get_executor().execute("list_processes", {}, user_id="mobile")


@router.get("/computer/screenshot")
async def computer_screenshot(_: Dict[str, Any] = Depends(require_device)):
    """截一张电脑屏幕，直接回 PNG 给手机。"""
    import os as _os

    from fastapi.responses import FileResponse

    from zhiyan_web.computer.services.executor import get_executor

    result = await get_executor().execute("take_screenshot", {}, user_id="mobile")
    data = result.get("result") if result.get("success") else None
    path = str((data or {}).get("path") or "")
    if not path or not _os.path.isfile(path):
        raise HTTPException(status_code=500, detail="截屏失败")
    return FileResponse(path, media_type="image/png")


# ── 好感度 ──────────────────────────────────────────────────────────
@router.get("/likability/status")
async def likability_status(_: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.likability.routers.likability import get_likability_status

    return await get_likability_status()


@router.post("/likability/interact")
async def likability_interact(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.likability.routers.likability import InteractRequest, interact

    return await interact(InteractRequest(type=str(payload.get("type") or "chat")))


# ── 图片生成 ────────────────────────────────────────────────────────
@router.post("/imagegen/generate")
async def imagegen_generate(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.imagegen.services.imagegen_service import USER_ID as IMAGEGEN_USER, generate_image

    return generate_image(IMAGEGEN_USER, str(payload.get("prompt") or ""))


@router.get("/imagegen/history")
async def imagegen_history(_: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.imagegen.services.imagegen_service import USER_ID as IMAGEGEN_USER, get_imagegen_history

    return get_imagegen_history(IMAGEGEN_USER)


# ── 翻译 ────────────────────────────────────────────────────────────
@router.get("/translate/languages")
async def translate_languages(_: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.translate.routers.translate import SUPPORTED_LANGUAGES

    return {"status": "success", "items": SUPPORTED_LANGUAGES}


@router.post("/translate")
async def translate_text(payload: Dict[str, Any], _: Dict[str, Any] = Depends(require_device)):
    from zhiyan_web.translate.routers.translate import TranslateRequest, translate_text as do_translate

    return await do_translate(
        TranslateRequest(
            text=str(payload.get("text") or ""),
            source_lang=str(payload.get("source_lang") or "auto"),
            target_lang=str(payload.get("target_lang") or "zh-CN"),
        )
    )


@router.get("/music/stream")
async def music_stream(filename: str = Query(default=""), token: str = Query(default="")):
    """音频流：播放器不方便带 Authorization 头，这里改用 ?token= 校验；支持 Range 拖动。"""
    import os as _os

    from fastapi.responses import FileResponse

    from zhiyan_web.config.settings import DATA_DIR, SONGS_DIR

    if not get_store().verify_token(token):
        raise HTTPException(status_code=401, detail="token 无效")
    name = _os.path.basename((filename or "").strip())
    if not name:
        raise HTTPException(status_code=400, detail="filename 必填")
    search_paths = [
        SONGS_DIR,
        _os.path.join(DATA_DIR, "plugins_data", "astrbot_plugin_music", "songs"),
        _os.path.join(DATA_DIR, "Songs"),
        _os.path.join(_os.path.dirname(DATA_DIR), "ZhiYan agent", "data", "Songs"),
    ]
    full = ""
    for base in search_paths:
        candidate = _os.path.join(base, name)
        if _os.path.isfile(candidate):
            full = candidate
            break
    if not full:
        raise HTTPException(status_code=404, detail="音乐文件不存在")
    return FileResponse(full)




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

# -*- coding: utf-8 -*-
"""局域网 IM 路由：/api/mobile/im/*

身份：设备 token 里的 device_id；首次调用 /register 设置昵称。
实时：新消息 / 在线状态通过 /api/mobile/events 的 WebSocket 广播。
"""
from __future__ import annotations

import asyncio
import logging
from typing import Any, Dict

from fastapi import APIRouter, Depends, HTTPException, Query

from .auth import get_store as get_device_store
from .events import publish
from .im import get_store as get_im_store
from .routers import require_device

router = APIRouter(prefix="/api/mobile/im", tags=["mobile-im"])

logger = logging.getLogger("ZhiYanWeb.MobileIM")

# 「和 Furina Agent 聊天」的桥接任务：按 IM 会话串行执行，避免同一会话并发跑多轮 Agent
_agent_tasks: set = set()
_agent_locks: Dict[str, asyncio.Lock] = {}


def _uid(device: Dict[str, Any]) -> str:
    return device["device_id"]


def _format_questions(questions: Any) -> str:
    """把 ask_questions 的结构化问题转成 IM 里可读的文本。"""
    lines = []
    for q in questions or []:
        if not isinstance(q, dict):
            continue
        text = str(q.get("question") or "").strip()
        options = q.get("options") or []
        if text and options:
            text += "（选项：" + " / ".join(str(o) for o in options) + "）"
        if text:
            lines.append("· " + text)
    return "\n".join(lines)


def _post_agent_message(conv_id: str, text: str) -> None:
    """把 Agent 的最终回复写入 IM，并广播给在线的手机端。"""
    try:
        msg = get_im_store().add_message(conv_id, "agent", text)
    except Exception:
        logger.exception("写入 IM Agent 回复失败")
        return
    publish(
        "message.new",
        conversation_id=conv_id,
        message=msg,
        title="Furina Agent",
        body=text[:80],
    )


async def _collect_agent_reply(chat_manager, session_id: str, text: str) -> str:
    """跑一轮 Agent 流，收集最终文本；审批事件同步推给手机通知。"""
    conv = chat_manager.get_conversation(session_id)
    if not (conv.title or "").strip():
        conv.title = "Furina Agent（手机）"

    chunks = []
    async for event in chat_manager.chat_with_tools_stream(text, conv_id=session_id):
        kind = event.get("type")
        if kind == "chunk":
            chunks.append(str(event.get("text") or ""))
        elif kind == "approval_request":
            body = " · ".join(
                b for b in (str(event.get("tool") or ""), str(event.get("target") or "")) if b
            ) or str(event.get("detail") or "")[:120]
            publish(
                "approval.requested",
                session_id=session_id,
                approval_id=str(event.get("id") or ""),
                title="需要授权",
                body=body[:120],
            )
        elif kind == "question":
            formatted = _format_questions(event.get("questions"))
            if formatted:
                chunks.append("我需要先确认几个问题：\n" + formatted)
        elif kind == "error":
            chunks.append("\n（" + str(event.get("message") or "生成出错") + "）")
    return "".join(chunks).strip()


async def _agent_reply(conv_id: str, text: str) -> None:
    lock = _agent_locks.setdefault(conv_id, asyncio.Lock())
    async with lock:
        from zhiyan_web.core import chat_manager

        session_id = f"im_{conv_id}"
        try:
            if chat_manager is None:
                reply = "（电脑端 Agent 还没准备好，请稍后再试）"
            else:
                reply = await _collect_agent_reply(chat_manager, session_id, text)
        except asyncio.CancelledError:
            raise
        except Exception as exc:
            logger.exception("IM 桥接 Agent 失败")
            reply = f"（出错了：{exc}）"
        _post_agent_message(conv_id, reply or "（这次没有生成文字回复）")


def _start_agent_reply(conv_id: str, text: str) -> None:
    task = asyncio.create_task(_agent_reply(conv_id, text))
    _agent_tasks.add(task)
    task.add_done_callback(_agent_tasks.discard)


@router.post("/register")
async def register(payload: Dict[str, Any], device: Dict[str, Any] = Depends(require_device)):
    user = get_im_store().ensure_user(_uid(device), str(payload.get("nickname") or ""), str(payload.get("avatar") or ""))
    return {"status": "success", "user": user}


@router.get("/me")
async def me(device: Dict[str, Any] = Depends(require_device)):
    store = get_im_store()
    user = store.ensure_user(_uid(device), "", "")
    return {"status": "success", "user": user}


@router.get("/users")
async def users(device: Dict[str, Any] = Depends(require_device)):
    store = get_im_store()
    store.touch(_uid(device))
    return {"status": "success", "items": store.list_users(exclude=_uid(device))}


@router.get("/conversations")
async def conversations(device: Dict[str, Any] = Depends(require_device)):
    store = get_im_store()
    store.touch(_uid(device))
    return {"status": "success", "items": store.list_conversations(_uid(device))}


@router.post("/conversations")
async def create_conversation(payload: Dict[str, Any], device: Dict[str, Any] = Depends(require_device)):
    peer = str(payload.get("peer") or "").strip()
    if not peer:
        raise HTTPException(status_code=400, detail="peer 必填（对方 device_id，或 agent）")
    store = get_im_store()
    store.ensure_user(_uid(device), "", "")
    conv = store.create_conversation(_uid(device), peer, str(payload.get("title") or ""))
    return {"status": "success", "conversation": conv}


@router.get("/conversations/{conv_id}/messages")
async def messages(
    conv_id: str,
    before: float = Query(default=0),
    limit: int = Query(default=50, ge=1, le=200),
    device: Dict[str, Any] = Depends(require_device),
):
    store = get_im_store()
    convs = {c["id"] for c in store.list_conversations(_uid(device))}
    if conv_id not in convs:
        raise HTTPException(status_code=404, detail="会话不存在或无权访问")
    items = store.messages(conv_id, before=before, limit=limit)
    # 拉最新一页（不含 before 翻旧账）视为已读；只前进不后退
    if not before:
        store.mark_read(_uid(device), conv_id, (items[-1].get("ts") if items else 0))
    return {"status": "success", "items": items}


@router.post("/conversations/{conv_id}/messages")
async def send_message(conv_id: str, payload: Dict[str, Any], device: Dict[str, Any] = Depends(require_device)):
    body = str(payload.get("body") or "").strip()
    kind = str(payload.get("kind") or "text")
    if not body:
        raise HTTPException(status_code=400, detail="body 不能为空")
    store = get_im_store()
    convs = {c["id"]: c for c in store.list_conversations(_uid(device))}
    conv = convs.get(conv_id)
    if conv is None:
        raise HTTPException(status_code=404, detail="会话不存在或无权访问")
    msg = store.add_message(conv_id, _uid(device), body, kind)
    # 正在这个会话里发言，之前的消息视为已读
    store.mark_read(_uid(device), conv_id, msg.get("ts") or 0)
    publish(
        "message.new",
        conversation_id=conv_id,
        message=msg,
        title="新消息",
        body=body[:80],
    )
    # 和 Furina Agent 的单聊：转到 Agent 引擎，回复通过 message.new 推回
    if kind == "text" and conv.get("peer") == "agent":
        _start_agent_reply(conv_id, body)
    return {"status": "success", "message": msg}

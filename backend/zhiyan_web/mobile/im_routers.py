# -*- coding: utf-8 -*-
"""局域网 IM 路由：/api/mobile/im/*

身份：设备 token 里的 device_id；首次调用 /register 设置昵称。
实时：新消息 / 在线状态通过 /api/mobile/events 的 WebSocket 广播。
"""
from __future__ import annotations

from typing import Any, Dict

from fastapi import APIRouter, Depends, HTTPException, Query

from .auth import get_store as get_device_store
from .events import publish
from .im import get_store as get_im_store
from .routers import require_device

router = APIRouter(prefix="/api/mobile/im", tags=["mobile-im"])


def _uid(device: Dict[str, Any]) -> str:
    return device["device_id"]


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
    return {"status": "success", "items": store.messages(conv_id, before=before, limit=limit)}


@router.post("/conversations/{conv_id}/messages")
async def send_message(conv_id: str, payload: Dict[str, Any], device: Dict[str, Any] = Depends(require_device)):
    body = str(payload.get("body") or "").strip()
    kind = str(payload.get("kind") or "text")
    if not body:
        raise HTTPException(status_code=400, detail="body 不能为空")
    store = get_im_store()
    convs = {c["id"] for c in store.list_conversations(_uid(device))}
    if conv_id not in convs:
        raise HTTPException(status_code=404, detail="会话不存在或无权访问")
    msg = store.add_message(conv_id, _uid(device), body, kind)
    publish(
        "message.new",
        conversation_id=conv_id,
        message=msg,
        title="新消息",
        body=body[:80],
    )
    return {"status": "success", "message": msg}

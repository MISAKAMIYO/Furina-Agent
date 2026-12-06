# -*- coding: utf-8 -*-
"""局域网 IM 服务（类似 QQ 的最小子集）：用户、会话、消息、实时推送。

存储：data/mobile_im.json（单文件，限制消息总数，够局域网小规模使用）。
身份：沿用移动端设备 token，device_id 即用户 id；首次注册时设置昵称。

设计约束：
- 不依赖外网、不依赖数据库服务，随 Furina Agent 一起启动即可用。
- Furina Agent 作为特殊联系人（type=agent）保留，后续再桥接会话。
"""
from __future__ import annotations

import json
import os
import threading
import time
import uuid
from typing import Any, Dict, List, Optional

MAX_MESSAGES = 3000      # 总消息上限（超出丢最旧）
MAX_BODY = 4000          # 单条文本上限


class ImStore:
    def __init__(self, path: str):
        self.path = path
        self._lock = threading.RLock()
        self._data: Dict[str, Any] = {"users": {}, "conversations": {}, "messages": []}
        self._load()

    # ── 持久化 ────────────────────────────────────────────────
    def _load(self) -> None:
        os.makedirs(os.path.dirname(self.path) or ".", exist_ok=True)
        if os.path.isfile(self.path):
            try:
                with open(self.path, encoding="utf-8") as f:
                    data = json.load(f)
                if isinstance(data, dict):
                    self._data = data
            except Exception:
                pass
        had_reads = isinstance(self._data.get("reads"), dict)
        for key, default in (("users", {}), ("conversations", {}), ("messages", []), ("reads", {})):
            self._data.setdefault(key, default)
        # 旧数据没有已读记录：把历史消息一次性视为已读，
        # 避免升级后一打开首页就冒出大量未读。
        if not had_reads and self._data["messages"]:
            now = time.time()
            self._data["reads"] = {}
            for conv in self._data["conversations"].values():
                for member in conv.get("members") or []:
                    self._data["reads"].setdefault(member, {})[conv["id"]] = now
            self._save()

    def _save(self) -> None:
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self._data, f, ensure_ascii=False)
        os.replace(tmp, self.path)

    # ── 用户 ──────────────────────────────────────────────────
    def ensure_user(self, device_id: str, nickname: str, avatar: str = "") -> Dict[str, Any]:
        with self._lock:
            user = self._data["users"].get(device_id)
            now = time.time()
            if not user:
                user = {
                    "id": device_id,
                    "nickname": (nickname or "手机用户")[:24],
                    "avatar": avatar,
                    "created_at": now,
                    "last_seen": now,
                    "agent": False,
                }
                self._data["users"][device_id] = user
            else:
                if nickname:
                    user["nickname"] = nickname[:24]
                if avatar:
                    user["avatar"] = avatar
                user["last_seen"] = now
            self._ensure_agent_user()
            self._save()
            return dict(user)

    def _ensure_agent_user(self) -> None:
        agent = self._data["users"].get("agent")
        if not agent:
            self._data["users"]["agent"] = {
                "id": "agent",
                "nickname": "Furina Agent",
                "avatar": "",
                "created_at": time.time(),
                "last_seen": time.time(),
                "agent": True,
            }

    def list_users(self, exclude: str = "") -> List[Dict[str, Any]]:
        with self._lock:
            self._ensure_agent_user()
            items = [dict(u) for u in self._data["users"].values() if u["id"] != exclude]
            items.sort(key=lambda u: (not u.get("agent"), -(u.get("last_seen") or 0)))
            return items

    def touch(self, device_id: str) -> None:
        with self._lock:
            u = self._data["users"].get(device_id)
            if u:
                u["last_seen"] = time.time()
                self._save()

    # ── 会话 ──────────────────────────────────────────────────
    def create_conversation(self, owner: str, peer: str, title: str = "") -> Dict[str, Any]:
        """单聊会话：两端相同即命中已有会话。peer=agent 时是 Furina Agent 会话。"""
        with self._lock:
            self._ensure_agent_user()
            members = sorted([owner, peer])
            for conv in self._data["conversations"].values():
                if conv.get("type") == "direct" and sorted(conv.get("members") or []) == members:
                    return dict(conv)
            conv_id = "c_" + uuid.uuid4().hex[:12]
            conv = {
                "id": conv_id,
                "type": "direct",
                "title": title or "",
                "members": members,
                "created_at": time.time(),
                "updated_at": time.time(),
            }
            self._data["conversations"][conv_id] = conv
            self._save()
            return dict(conv)

    def _unread_map(self, user_id: str) -> Dict[str, int]:
        """按会话统计未读数：他人发来、且晚于本设备最后已读时间的消息。"""
        reads = (self._data.get("reads") or {}).get(user_id) or {}
        # 只统计「我参与的会话」，避免历史脏数据把别人的会话算进来
        mine = {
            c["id"]
            for c in self._data["conversations"].values()
            if user_id in (c.get("members") or [])
        }
        counts: Dict[str, int] = {}
        for msg in self._data["messages"]:
            if msg.get("sender") == user_id:
                continue
            cid = msg.get("conversation_id")
            if cid not in mine:
                continue
            if (msg.get("ts") or 0) > (reads.get(cid) or 0):
                counts[cid] = counts.get(cid, 0) + 1
        return counts

    def mark_read(self, user_id: str, conv_id: str, ts: float = 0) -> float:
        """记录某设备在某会话的最后已读时间（只前进不后退）。"""
        with self._lock:
            per_user = self._data.setdefault("reads", {}).setdefault(user_id, {})
            current = per_user.get(conv_id) or 0
            target = max(current, ts or time.time())
            if target > current:
                per_user[conv_id] = target
                self._save()
            return target

    def list_conversations(self, user_id: str) -> List[Dict[str, Any]]:
        with self._lock:
            unread = self._unread_map(user_id)
            out = []
            for conv in self._data["conversations"].values():
                if user_id not in (conv.get("members") or []):
                    continue
                last = self._last_message(conv["id"])
                peer = next((m for m in conv["members"] if m != user_id), "")
                peer_user = self._data["users"].get(peer, {})
                out.append(
                    {
                        **conv,
                        "peer": peer,
                        "peer_name": peer_user.get("nickname", peer),
                        "last_message": last.get("body", "") if last else "",
                        "last_ts": last.get("ts", conv["created_at"]) if last else conv["created_at"],
                        "unread": unread.get(conv["id"], 0),
                    }
                )
            out.sort(key=lambda c: -(c.get("last_ts") or 0))
            return out

    def _last_message(self, conv_id: str) -> Optional[Dict[str, Any]]:
        for msg in reversed(self._data["messages"]):
            if msg["conversation_id"] == conv_id:
                return msg
        return None

    # ── 消息 ──────────────────────────────────────────────────
    def add_message(self, conv_id: str, sender: str, body: str, kind: str = "text") -> Dict[str, Any]:
        body = (body or "")[:MAX_BODY]
        with self._lock:
            conv = self._data["conversations"].get(conv_id)
            if not conv:
                raise KeyError("会话不存在")
            msg = {
                "id": "m_" + uuid.uuid4().hex[:12],
                "conversation_id": conv_id,
                "sender": sender,
                "kind": kind,
                "body": body,
                "ts": time.time(),
            }
            self._data["messages"].append(msg)
            if len(self._data["messages"]) > MAX_MESSAGES:
                self._data["messages"] = self._data["messages"][-MAX_MESSAGES:]
            conv["updated_at"] = msg["ts"]
            self._save()
            return dict(msg)

    def messages(self, conv_id: str, before: float = 0, limit: int = 50) -> List[Dict[str, Any]]:
        with self._lock:
            items = [
                dict(m)
                for m in self._data["messages"]
                if m["conversation_id"] == conv_id and (not before or m["ts"] < before)
            ]
            return items[-max(1, min(limit, 200)):]


_store: Optional[ImStore] = None


def get_store() -> ImStore:
    global _store
    if _store is None:
        from zhiyan_web.config import DATA_DIR

        _store = ImStore(os.path.join(DATA_DIR, "mobile_im.json"))
    return _store

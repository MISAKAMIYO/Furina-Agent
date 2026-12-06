# -*- coding: utf-8 -*-
"""移动端鉴权：一次性配对码 → 设备 token（HMAC 签名，可撤销）。

存储：data/mobile_devices.json
    {
      "secret": "<hex>",
      "devices": {
         "<device_id>": {"name": "...", "created_at": 1790..., "last_seen": 1790..., "revoked": false}
      }
    }

Token 结构：base64url(payload).hex_hmac
    payload = {"d": device_id, "exp": unix_ts}
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import json
import logging
import os
import secrets
import threading
import time
from typing import Any, Dict, Optional

logger = logging.getLogger(__name__)

PAIR_TTL = 300          # 配对码有效期（秒）
PAIR_MAX_ATTEMPTS = 5   # 单个配对码最多尝试次数
# 设备 token 有效期（秒）；0 = 长期有效。
# 手机端只要设备没被撤销就一直可用，不再因为过期被迫重新配对。
TOKEN_TTL = 0


def _b64e(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).decode().rstrip("=")


def _b64d(text: str) -> bytes:
    pad = "=" * (-len(text) % 4)
    return base64.urlsafe_b64decode(text + pad)


class DeviceStore:
    def __init__(self, path: str):
        self.path = path
        self._lock = threading.RLock()
        self._data: Dict[str, Any] = {"secret": "", "devices": {}}
        self._codes: Dict[str, Dict[str, Any]] = {}
        self._last_save = 0.0
        self._load()

    # ── 持久化 ────────────────────────────────────────────────
    def _load(self) -> None:
        os.makedirs(os.path.dirname(self.path) or ".", exist_ok=True)
        if os.path.isfile(self.path):
            try:
                with open(self.path, "r", encoding="utf-8") as f:
                    data = json.load(f)
                if isinstance(data, dict) and data.get("secret"):
                    self._data = data
                else:
                    logger.warning("设备表内容异常，按损坏处理：%s", self.path)
                    self._backup_broken()
            except Exception as exc:
                # 文件损坏/半写时不能直接覆盖：先备份，保住最后一份可用数据
                logger.error("读取设备表失败（%s）：%s", self.path, exc)
                self._backup_broken()
        if not self._data.get("secret"):
            # 换密钥等于让所有已配对手机的 token 立刻失效，这里必须留痕
            self._data["secret"] = secrets.token_hex(32)
            self._save()
            logger.warning("设备表无密钥，已生成新密钥：%s（旧 token 全部失效，需重新配对）", self.path)
        self._data.setdefault("devices", {})

    def _backup_broken(self) -> None:
        try:
            if os.path.isfile(self.path):
                os.replace(self.path, self.path + ".broken")
        except Exception:
            pass

    def _save(self) -> None:
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self._data, f, ensure_ascii=False, indent=2)
        os.replace(tmp, self.path)

    @property
    def secret(self) -> bytes:
        return bytes.fromhex(self._data["secret"])

    # ── 配对码 ────────────────────────────────────────────────
    def new_pair_code(self, ttl: int = PAIR_TTL) -> Dict[str, Any]:
        code = f"{secrets.randbelow(1000000):06d}"
        with self._lock:
            self._codes[code] = {"exp": time.time() + ttl, "attempts": 0}
            # 顺手清理过期码
            now = time.time()
            for k in [k for k, v in self._codes.items() if v["exp"] < now]:
                self._codes.pop(k, None)
        return {"code": code, "expires_in": ttl}

    def consume_pair_code(self, code: str) -> bool:
        """校验并消费配对码；失败一次计数，超过上限作废。"""
        code = str(code or "").strip()
        with self._lock:
            item = self._codes.get(code)
            if not item:
                return False
            if item["exp"] < time.time():
                self._codes.pop(code, None)
                return False
            item["attempts"] += 1
            if item["attempts"] > PAIR_MAX_ATTEMPTS:
                self._codes.pop(code, None)
                return False
            self._codes.pop(code, None)  # 一次性
            return True

    # ── token ────────────────────────────────────────────────
    def _sign(self, payload: str) -> str:
        return hmac.new(self.secret, payload.encode(), hashlib.sha256).hexdigest()

    def issue_token(self, device_id: str, ttl: Optional[int] = None) -> Dict[str, Any]:
        """签发设备 token；ttl<=0（默认）表示长期有效，只受设备撤销约束。"""
        ttl = TOKEN_TTL if ttl is None else ttl
        exp = 0 if ttl <= 0 else int(time.time()) + ttl
        payload = _b64e(json.dumps({"d": device_id, "exp": exp}, separators=(",", ":")).encode())
        return {"token": f"{payload}.{self._sign(payload)}", "expires_at": exp}

    def verify_token(self, token: str) -> Optional[Dict[str, Any]]:
        try:
            payload, sig = str(token or "").split(".", 1)
        except ValueError:
            return None
        if not hmac.compare_digest(sig, self._sign(payload)):
            return None
        try:
            data = json.loads(_b64d(payload))
        except Exception:
            return None
        exp = int(data.get("exp") or 0)
        if exp and exp < time.time():   # exp=0 视为长期有效
            return None
        device = self._data["devices"].get(data.get("d"))
        if not device or device.get("revoked"):
            return None
        return {"device_id": data["d"], **device}

    # ── 设备管理 ──────────────────────────────────────────────
    def register_device(self, device_id: str, name: str) -> None:
        with self._lock:
            self._data["devices"][device_id] = {
                "name": name or "Android 手机",
                "created_at": time.time(),
                "last_seen": time.time(),
                "revoked": False,
            }
            self._save()

    def touch(self, device_id: str) -> None:
        with self._lock:
            item = self._data["devices"].get(device_id)
            if not item:
                return
            item["last_seen"] = time.time()
            # 每 60 秒最多落盘一次：既不让每个请求都写文件，
            # 又保证电脑端重启后设备表里的最后在线时间不会丢。
            now = time.time()
            if now - self._last_save >= 60:
                self._last_save = now
                try:
                    self._save()
                except Exception as exc:
                    logger.warning("保存设备表失败：%s", exc)

    def list_devices(self) -> list:
        with self._lock:
            return [
                {"device_id": k, **v}
                for k, v in sorted(self._data["devices"].items(), key=lambda kv: kv[1].get("last_seen") or 0, reverse=True)
            ]

    def revoke(self, device_id: str) -> bool:
        with self._lock:
            item = self._data["devices"].get(device_id)
            if not item:
                return False
            item["revoked"] = True
            self._save()
            return True


_store: Optional[DeviceStore] = None


def get_store() -> DeviceStore:
    global _store
    if _store is None:
        from zhiyan_web.config import DATA_DIR

        _store = DeviceStore(os.path.join(DATA_DIR, "mobile_devices.json"))
    return _store

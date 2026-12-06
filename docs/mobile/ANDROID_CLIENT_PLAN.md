# Furina Agent · Android 原生客户端方案（v1）

**已定决策（2026-11-29）**：仅 Android、Kotlin + Compose 原生、局域网 + Tailscale 组网、侧载 APK、首版纯文字 MVP、需要电脑端事件推送。

---

## 1. 总体架构

```
┌─────────────┐      Tailscale 虚拟内网（加密）      ┌──────────────────────────┐
│ Android App │  ───────────────────────────────▶  │ PC: Furina Agent 后端      │
│ (Kotlin)    │   HTTP + SSE + WebSocket           │ FastAPI + uvicorn         │
│             │  ◀───────────────────────────────  │ /api/mobile/*（新增）      │
└─────────────┘        事件/推送（WS 常驻）           └──────────────────────────┘
        │                                                    │
        └── 本地通知（任务完成 / 异常 / 更新可用）  ◀────── 事件总线（新增）
```

- 电脑端不暴露公网：手机通过 Tailscale 拿到 `100.x.x.x` 地址，与电脑同网段。
- 后端在 `0.0.0.0` 监听固定端口（默认 `58370`），要求 Bearer token；也可只绑 Tailscale 网卡。
- 推送不依赖 FCM：App 用前台服务保持 WebSocket，事件到达后发本地通知（Android 通知渠道）。

---

## 2. 电脑端改造（M0，先做）

### 2.1 固定端口 + 鉴权
- `desktop.py` 增加「移动端服务」开关：默认关闭；开启后固定端口 `58370`，失败则回退自动端口并在界面显示。
- 新增 `backend/zhiyan_web/mobile/`：
  - `auth.py`：配对码生成/校验、token 签发（HMAC-SHA256，密钥存 `data/mobile_secret.key`）、设备表 `data/mobile_devices.json`。
  - `routers.py`：`/api/mobile/*`。
  - `events.py`：进程内事件总线（asyncio.Queue 广播），供 WS 推送。
- 依赖注入：除 `/pair` 外所有移动接口强制 `Authorization: Bearer`。

### 2.2 接口契约
| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/mobile/pair` | `{code, device_id, device_name}` → `{token, expires_at, host, port}` |
| GET | `/api/mobile/status` | 版本、模型、BetterGI 状态、在线设备数 |
| GET | `/api/mobile/sessions?cursor=&limit=20` | 会话分页（含标题、最后一条预览、时间） |
| GET | `/api/mobile/sessions/{id}/messages?before=&limit=50` | 历史消息（含工具调用与结果） |
| POST | `/api/mobile/chat/send` | `{session_id, text}` → SSE 流 |
| POST | `/api/mobile/chat/stop` | `{session_id}` 中断生成 |
| POST | `/api/mobile/approvals/{approval_id}` | `{decision:"allow"|"deny"}` |
| POST | `/api/mobile/sessions` | 新建会话 |
| DELETE | `/api/mobile/sessions/{id}` | 删除会话 |
| WS | `/api/mobile/events?token=` | 事件推送（见 2.3） |
| POST | `/api/mobile/pair/code` | 电脑端生成一次性配对码（仅本机 127.0.0.1 可调） |
| GET/DELETE | `/api/mobile/devices`、`/api/mobile/devices/{id}` | 设备列表 / 踢下线 |

### 2.3 SSE 事件（与现有 agent-send-stream 对齐）
`thinking` / `reasoning` / `tool_call` / `tool_result` / `approval` / `todo` / `chunk` / `done` / `error`，每条都带 `seq`，断线重连用 `Last-Event-ID` 续传。

### 2.4 WebSocket 推送事件
```json
{"type":"task.done","session_id":"...","title":"一条龙完成","body":"耗时 42 分钟","ts":1790000000}
{"type":"task.error","session_id":"...","title":"BetterGI 任务异常","body":"脚本超时"}
{"type":"update.available","title":"BetterGI 0.68.0","body":"可更新"}
{"type":"approval.requested","session_id":"...","title":"需要授权","body":"执行命令：…"}
```
心跳：客户端每 30s 发 `{"type":"ping"}`，服务端回 `pong`；60s 无 pong 视为断线重连。

### 2.5 配对流程
1. 电脑端界面点「添加手机」→ 生成 6 位码，TTL 300s，一次性。
2. 界面显示二维码：`furina://pair?host=100.x.x.x&port=58370&code=123456`。
3. 手机扫码 → 调 `/pair` → 拿到 token → 存 EncryptedSharedPreferences。
4. 电脑端设备表记录 `device_id / name / last_seen`，可随时踢下线。

---

## 3. Android 工程结构

```
android/
├─ app/src/main/java/com/misaka/furina/
│  ├─ FurinaApp.kt                 // Hilt、通知渠道初始化
│  ├─ data/remote/                 // Retrofit + SSE(EventSource) + WebSocket
│  ├─ data/local/                  // Room：会话、消息缓存
│  ├─ data/repo/                   // ChatRepository（离线优先）
│  ├─ service/ConnectionService.kt // 前台服务：WS 常驻 + 重连
│  ├─ notify/NotifyCenter.kt       // 通知渠道与跳转
│  ├─ ui/pair/                     // 扫码配对页
│  ├─ ui/sessions/                 // 会话列表
│  ├─ ui/chat/                     // 流式聊天、工具卡、审批
│  └─ ui/settings/                 // 服务器地址、通知开关、退出
└─ build.gradle.kts
```

依赖：Compose BOM、Hilt、Retrofit + kotlinx.serialization、OkHttp（SSE/WS）、Room、DataStore、CameraX + ML Kit Barcode、Security-Crypto、Coil（图片）。

---

## 4. 里程碑与验收

| 阶段 | 内容 | 预估 | 验收标准 |
| --- | --- | --- | --- |
| M0 | 后端 `/api/mobile/*` + 鉴权 + 配对 + WS 事件 | 3–4 天 | curl 完成配对→发消息→收到 SSE→WS 收到 `task.done` |
| M1 | 工程骨架 + 配对页 + 会话列表 | 3 天 | 扫码配对成功，历史会话可加载 |
| M2 | 聊天空页 + 流式渲染 + 工具卡 + 审批 | 4 天 | 手机发一句话，逐字显示，工具卡与审批可用 |
| M3 | 前台服务 + WS 推送 + 通知点击跳转 | 3 天 | 电脑端任务结束 5s 内手机弹通知，点开进入对应会话 |
| M4 | 断线重连、离线缓存、打包 APK | 2 天 | 飞行模式 1 分钟后恢复，消息不丢；APK 可侧载 |

---

## 5. 风险与对策

1. **端口随机**：固定 58370；被占用则在界面提示而不是悄悄换端口。
2. **Tailscale IP 变化**：配对信息里存 host，设置页允许手动改；连不上时提示「检查 Tailscale 是否在线」。
3. **Android 后台限制**：用前台服务 + 常驻通知；引导用户在系统设置里关闭电池优化。
4. **SSE 断线丢字**：服务端保留最近 N 条事件，按 `Last-Event-ID` 续传。
5. **安全**：token 加密存储、配对码一次性 + 限 5 次尝试；危险操作（启动/停止/执行命令）要求设备在白名单。
6. **明文传输**：Tailscale 已加密；若同 Wi-Fi 直连，建议开启自签 TLS + 证书固定（v2 再做）。

---

## 6. 下一步

1. 先做 M0（后端），可在本机用 curl 完整验证，不依赖 Android 环境。
2. 再搭 M1 工程骨架，用真机（或模拟器）跑通配对。
3. 需要你提供：Android 真机型号与系统版本（决定 minSdk）、电脑的 Tailscale IP。

---

## 7. M0 完成情况（2026-11-29）

已落地：
- `backend/zhiyan_web/mobile/auth.py`：一次性配对码（TTL 300s、限 5 次）、HMAC token、设备表 `data/mobile_devices.json`、踢下线。
- `backend/zhiyan_web/mobile/events.py`：进程内事件总线（WebSocket 广播，队列满丢最旧）。
- `backend/zhiyan_web/mobile/routers.py`：`/api/mobile/pair/code|pair|status|sessions|sessions/{id}/messages|chat/send(SSE)|chat/stop|devices|events(WS)`。
- `app.py` 注册 mobile 路由；`desktop.py` 优先占用固定端口 `58370`（被占则回退随机）。
- BetterGI 任务完成 / 异常 / 版本可用 → 自动广播为 `task.done` / `task.error` / `update.available`。

本地验证（不依赖 Android）：
```bash
# 1) 生成配对码（仅本机可调）
curl -X POST http://127.0.0.1:58370/api/mobile/pair/code
# 2) 配对换 token
curl -X POST http://127.0.0.1:58370/api/mobile/pair -H "Content-Type: application/json" \
  -d '{"code":"<码>","device_id":"dev-1","device_name":"OnePlus 8T"}'
# 3) 带 token 调接口
curl http://127.0.0.1:58370/api/mobile/status -H "Authorization: Bearer <token>"
curl http://127.0.0.1:58370/api/mobile/sessions -H "Authorization: Bearer <token>"
# 4) SSE 发送
curl -N -X POST http://127.0.0.1:58370/api/mobile/chat/send -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" -d '{"text":"你好"}'
```

已验证：配对 200、无 token 401、SSE 事件序列 `reasoning → chunk×n → done`、WS `hello → task.done → pong`、固定端口优先/回退。

---

## 8. 修复记录（2026-12-05）

手机端联调中暴露的问题与处理，按出现顺序：

1. 新建会话后发第一条 404：`chat_send` 改用 `chat_manager.conversation_exists()` 校验，不再用会过滤空白会话的 `get_conversations_list()`。
2. 审批通知点进去看不到审批卡：`approval_broker.pending_requests()` 暴露公开字段并过滤已决定项，新增 `GET /api/mobile/approvals`，Android 进页面补拉并去重。
3. IM 通讯录里 Furina Agent 不回复：`im_routers` 把发给 `agent` 的文本消息桥接到 `chat_manager.chat_with_tools_stream()`，独立会话 `im_<conv_id>`，按会话串行，回复写回 IM 并广播。
4. IM 3 秒轮询 + 假未读：改为 `ImStore` 记录 `reads[user][conv]` 真实未读，Android 用共享 `MobileEvents` WebSocket 事件驱动刷新，15 秒兜底轮询。
5. SSE 断线就丢回复（风险 4）：`mobile/runs.py` 的 `SessionRun` 把生成与连接解耦，事件按 `seq` 缓冲；关闭 SSE 只取消订阅，不再 cancel 生成；新增 `GET /api/mobile/chat/stream?session_id=&after=` 与 `GET /api/mobile/chat/run`，Android 重进聊天页或断流后按游标续传。
6. 重启手机要重新配对：
   - 电脑端：`TOKEN_TTL = 0`（长期有效，只受「设备撤销」约束），新增 `POST /api/mobile/token/refresh` 静默续签；设备表解析损坏时先备份 `.broken` 再重建，不再静默换密钥；`touch()` 每 60 秒落盘一次，重启后 `last_seen` 不丢。
   - 手机端：`AppContainer.openPrefs()` 加密存储失败时回退普通存储（并优先沿用已降级的那份），避免 Keystore 异常导致「重启即未配对」；普通请求 401 自动续签并重试一次；App 启动时静默续签；新增「用现有配对连接此地址」，电脑换 IP/端口时只改地址、不重新扫码。
7. 后台推送被系统掐断：前台服务类型由 `dataSync` 改成 `remoteMessaging`（补 `FOREGROUND_SERVICE_REMOTE_MESSAGING` 权限），避开 Android 14/15 的每天 6 小时限额；系统重启服务时若用户已关「后台推送」则不再常驻。
8. 安装包瘦身：只打 `arm64-v8a` / `armeabi-v7a`，去掉模拟器 ABI，省约 11MB（ML Kit 的 `libbarhopper_v3.so` 每个 ABI 约 5MB）；`versionCode` 提到 2、`versionName` 0.2.0，方便区分升级。
9. 首页会话列表显示时间（今天显示时刻、昨天显示「昨天」、更早显示日期），会话空预览也能看出最后活跃时间。
10. IM 未读显示完善：底部「消息」tab 用 `BadgedBox` 显示未读总数（>99 显示 99+）；首页改用 `repeatOnLifecycle(RESUMED)` 刷新，从聊天页返回或切回前台都会重算，不再依赖单一 `ON_RESUME` 事件；后端 `_unread_map()` 只统计自己参与的会话，避免脏数据串味。

# 手机端转向：局域网 IM + Furina Agent 保留

> 决策（2026-12-04）：手机端从「Agent 遥控器」扩展为「局域网通讯软件（类 QQ）」；
> 原来对接 Furina Agent 的配对/会话/工具/审批全部保留，作为内置的「Furina Agent」联系人，后续再打通。

## 一、架构

```
手机 A ─┐                        ┌─ /api/mobile/im/*     用户/会话/消息
        ├─ 局域网或 Tailscale ──▶ 电脑（Furina Agent 后端）
手机 B ─┘                        └─ /api/mobile/*        Agent 配对/对话/事件
```

- 电脑端就是「服务器」：开机常驻，`0.0.0.0:58370`，非本机请求只允许 `/api/mobile/*`（已有守卫）。
- 身份：设备 token 里的 `device_id`；首次进 App 设昵称，作为 IM 用户。
- 「Furina Agent」是内置联系人（`im` 用户表里 `agent`），点进去仍是原来的 Agent 聊天。

## 二、数据模型（`data/mobile_im.json`）

| 实体 | 字段 |
| --- | --- |
| user | id(=device_id), nickname, avatar, last_seen, agent(bool) |
| conversation | id, type(direct), members[2], title, created_at, updated_at |
| message | id, conversation_id, sender, kind(text/image), body, ts |

限制：消息总量 3000 条（超出丢最旧），单条 4000 字。局域网小规模够用，后续要上量再换 SQLite。

## 三、接口（已实现，2026-12-04）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/mobile/im/register` | 设置昵称，返回用户 |
| GET | `/api/mobile/im/me` | 我的资料 |
| GET | `/api/mobile/im/users` | 联系人（含 Furina Agent，置顶） |
| GET | `/api/mobile/im/conversations` | 会话列表（带最后一条消息、peer 名称） |
| POST | `/api/mobile/im/conversations` | `{peer}` 建/取单聊 |
| GET | `/api/mobile/im/conversations/{id}/messages` | 历史（`before` 游标） |
| POST | `/api/mobile/im/conversations/{id}/messages` | 发消息，并广播 `message.new` |

实时：发消息会往 `/api/mobile/events` 的 WebSocket 推 `message.new`（`conversation_id` + `message`），手机端可直接弹通知/刷新列表。

## 四、手机端改造（在现有工程上改）

1. 底部导航三页：**消息 / 通讯录 / 我**。
2. 消息页：会话列表（头像圆形色块 + 昵称 + 最后一条 + 时间），置顶「Furina Agent」。
3. 通讯录：`/im/users` 列表，点「发消息」建会话并进聊天。
4. IM 聊天页：复用现有气泡/输入框，改为调 `/im/...`；消息来自 WebSocket 时实时插入。
5. 「我」页：昵称修改、服务器地址（内网 IP / Tailscale IP）、配对入口、后台保活、断开。
6. Furina Agent 聊天页保持现状（工具卡/审批/插话），入口从会话列表进入。

## 五、里程碑

| 阶段 | 内容 | 预估 |
| --- | --- | --- |
| I1 | 后端 IM（已完成） | — |
| I2 | 底部导航 + 会话列表 + 通讯录（读接口） | 1 天 |
| I3 | IM 聊天页（发/收/实时刷新） | 1 天 |
| I4 | 「我」页 + 昵称 + 服务器地址 + 局域网探测（ping） | 0.5 天 |
| I5 | 未读数、消息通知、离线补拉 | 1 天 |
| I6 | Agent 联系人打通（IM 会话与 Agent 会话互转） | 后续 |

## 六、局域网使用说明

1. 电脑端启动后监听 `0.0.0.0:58370`；`ipconfig` 看 IPv4（如 `192.168.1.23`）。
2. 手机与电脑同一 Wi-Fi：App 里填 `http://192.168.1.23:58370`。
3. 不在同一网络：两端装 Tailscale，填 `http://100.x.x.x:58370`。
4. 地址正确性可先用 `GET /api/mobile/ping` 验证（无需 token，返回主机名）。

## 七、风险与边界

1. 没有端到端加密：局域网明文 HTTP（Tailscale 隧道自带加密）；不要把 58370 映射到公网。
2. 无账号体系：身份 = 设备，换设备需重新配对；不做找回密码。
3. 消息不加密存储：`data/mobile_im.json` 明文，电脑被别人用能看到。
4. 群聊暂不做（数据模型留了 type 字段，后续扩）。

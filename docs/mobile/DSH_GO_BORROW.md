# 从 DSH Go 抄什么、怎么抄（Furina Agent Android）

参考对象：[ccch1mneyyy/dsh-go](https://github.com/ccch1mneyyy/dsh-go)（AGPL-3.0，社区项目）。
**只借鉴交互与工程做法，不复制代码**——我们是 MIT，抄 AGPL 代码会让整个项目被迫 AGPL。

---

## 一、现状对照

| 能力 | DSH Go | 我们（M1–M3） | 差距 |
| --- | --- | --- | --- |
| 扫码/配对 | 有 | 有（二维码 + 6 位码） | 无 |
| 流式对话 | 有 | 有（SSE） | 无 |
| 工具卡片 | 原生卡片 | 有（名称/参数/状态/预览） | 缺结构化参数与展开 |
| 审批 | 有 | 有（允许一次/拒绝） | 无 |
| **插话队列** | 生成中可排队、可「立即发送」 | 只能等回复结束再发 | **要补** |
| **过程折叠** | 完成后过程收成一行 | 卡片平铺，长会话很吵 | **要补** |
| **厂商保活引导** | 检测被杀 → 直达各家省电设置 | 只有前台服务 | **要补** |
| 远程主机 | SSH / DSHarness Remote | 直连 HTTP（Tailscale） | 可选 |
| 分享卡/回放 | 有 | 无 | 二期 |
| 桌宠/主题 | 有 | 只有一套水蓝主题 | 二期 |

---

## 二、插话队列（优先级最高）

**目标**：AI 正在逐字输出时，用户还能输入。消息进入队列，底部显示「1 条排队中」；点「立即发送」立刻打断当前回复并发出。

**后端**（`backend/zhiyan_web/mobile/routers.py`）
1. 现有 `chat/send` 是「一个请求一条流」，客户端断开即取消（StreamingResponse 会触发 CancelledError）。
2. 新增 `POST /api/mobile/chat/interrupt {session_id}`：调用 `chat_manager` 的取消机制（若无则用当前正在跑的 task 表），返回是否成功。
3. 需要维护「每个 session 当前在跑的生成任务」映射，供 interrupt 精确取消（现在只有前端断开这一条路）。

**客户端**（`ui/chat/`）
1. `ChatViewModel` 增加 `queue: MutableList<String>`。
2. `sending == true` 时点发送 → 入队，UI 显示「排队 1 条」+「立即发送」。
3. 「立即发送」= `Api.interrupt(sessionId)` → 关闭当前 SSE → 发送队列里的第一条。
4. 当前流结束后自动发下一条（`done` 回调里检查队列）。
5. 历史里被中断的回复保留「（已中断）」标记，不要静默丢弃。

**风险**：后端取消可能让工具执行到一半；只允许在「文本输出阶段」打断，工具执行中排队但不打断（用 SSE 最近事件类型判断）。

---

## 三、过程折叠

**目标**：一次回复里的「思考 + N 次工具调用」在完成后折叠成一行：`已执行 5 个工具 · 2m13s`，点开展开全部卡片。

**客户端做法**
1. `ChatItem` 增加 `ProcessGroup(startedAt, items: List<ChatItem>, collapsed: Boolean)`。
2. `tool_call` 到达时若上一条是文本气泡 → 新开一个 ProcessGroup；后续 `tool_call/tool_result/reasoning` 都塞进该组。
3. `done` 到达 → 组标记完成，算耗时，默认折叠。
4. UI：折叠态一行 `[▸] 已执行 5 个工具 · 2m13s`；展开态渲染原有工具卡。
5. 流式中显示「运行中 · 第 3 个工具」，让用户知道在干什么。

**注意**：审批卡不能折叠进去（需要用户操作），始终单独显示在组外。

---

## 四、厂商保活引导

**目标**：用户切后台被杀后，App 能提示并直达对应设置页，而不是只留一个前台服务。

**实现**
1. 检测：前台服务 `onTaskRemoved` / 心跳间隔超过 3 分钟无 pong → 记一次「疑似被杀」，下次打开时提示。
2. 跳转表（`Intent` 显式组件，失败则回退到应用详情页）：

| 厂商 | 目标页面 |
| --- | --- |
| 小米 | `com.miui.securitycenter` → 自启动管理 |
| 华为/荣耀 | `com.huawei.systemmanager` → 启动管理 |
| OPPO/一加 | `com.coloros.safecenter` → 自启动 |
| vivo | `com.vivo.permissionmanager` → 后台高耗电 |
| 三星 | `com.samsung.android.lool` → 电池 |

3. 另外申请 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（引导用户手动允许），并在设置页放一个「后台保活」入口，列出三步：允许自启动 / 关闭电池优化 / 锁定后台。
4. 一加 8T 是 ColorOS，重点做 `com.coloros.safecenter` 与「电池 → 应用耗电管理」。

---

## 五、实施顺序与工作量

| 步骤 | 内容 | 预估 | 验收 |
| --- | --- | --- | --- |
| 1 | 过程折叠（纯客户端）✅ 已实现 | 0.5 天 | 长会话里工具卡收成一行，点击展开 |
| 2 | 插话队列（客户端 + interrupt 接口）✅ 已实现 | 1 天 | 生成中发消息→入队；点立即发送→立刻切换 |
| 3 | 厂商保活引导 ✅ 已实现 | 0.5 天 | 一加 8T 上能跳到 ColorOS 自启动页 |
| 4 | （二期）分享卡 / 双模式 / 主题 | 2–3 天 | — |

## 六、明确不做

1. 不内置 Linux 运行时（我们是连电脑，不在手机上跑引擎）。
2. 不做 SSH 远程（Tailscale 已解决网络层，没必要再加 SSH 隧道）。
3. 不搬它的吉祥物/主题素材（品牌资产不开放）。

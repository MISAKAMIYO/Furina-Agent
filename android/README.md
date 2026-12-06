# Furina Agent · Android 客户端

Kotlin + Jetpack Compose 原生客户端，连接电脑端 `Furina Agent` 的 `/api/mobile/*`。
目标机型：一加 8T（Android 11+，minSdk 30）。

## 已完成（M1–M4 + 局域网 IM + 设置内配对）
1. 工程骨架：Gradle KTS + Compose + Navigation。
2. 配对页：手填 `http://<Tailscale IP>:58370` + 6 位配对码，或扫二维码（`furina://pair?host=&port=&code=`）。
3. 会话列表：拉取会话、**新建（+）/ 删除（带确认）**、刷新、断开配对、后台推送开关。
4. 聊天页：加载历史 + 发送消息，SSE 逐字渲染。
5. **工具调用卡片**：名称 / 参数 / 运行中→完成/失败 / 结果预览。
6. **审批卡片**：`approval_request` 到达时显示「拒绝 / 允许一次」，直接调 `/api/mobile/approvals/{id}`。
7. **后台推送（M3）**：前台服务保持 WebSocket（`/api/mobile/events`），任务完成/异常/更新/审批 → 系统通知；断线 2s→30s 退避重连。
8. token 用 `EncryptedSharedPreferences` 存；不写日志。
9. **插话队列（M4）**：生成中发消息会排队，底部显示「排队 N 条」；「立即发送」会中断当前生成并优先发这条（后端 `/api/mobile/chat/interrupt`）。
10. **过程折叠（M4）**：一次回复里的工具调用收成一行「已执行 N 个工具 · Xs」，点开看每张卡。
11. **厂商保活引导（M4）**：会话页「电池」图标 → 自启动 / 忽略电池优化 / 应用详情，ColorOS 单独跳转。
12. **局域网 IM（I2/I3）**：底部三页（消息 / 通讯录 / 我）；消息页置顶 Furina Agent，下面是 IM 会话；通讯录列出局域网设备，点击建会话；IM 聊天页 3 秒轮询收发。
13. **设置内配对（启动即首页）**：启动直接进「消息」页；地址/配对码/扫码/测试连接/断开都在「我 → 连接电脑」里；地址与 token 保存在手机本地（加密存储 + `last_host`），重启后自动恢复。

## 怎么构建

> Release 包需要本地签名：在 `android/keystore.properties` 写
> `storeFile=../../../keys/furina-release.jks`、`storePassword`、`keyAlias`、`keyPassword`。
> 该文件和 keystore 都已 gitignore，不会进仓库；没有它时 `assembleRelease` 产出未签名包。

```bash
./gradlew assembleDebug     # 调试包
./gradlew assembleRelease   # 签名包（需要 keystore.properties）
```

1. 安装 Android Studio（或命令行 SDK），JDK 17。
2. 用 Android Studio 打开本目录（`android/`），等待 Gradle 同步。
3. 连手机（USB 调试）→ Run，或 `./gradlew assembleDebug` 产出 `app/build/outputs/apk/debug/app-debug.apk`。
4. APK 侧载安装即可。

命令行构建（无 Android Studio 时）：
```bash
export ANDROID_HOME=$HOME/Android/Sdk
export JAVA_HOME=/path/to/jdk17
./gradlew assembleDebug
```

## 首次使用
1. 电脑端启动 Furina Agent，确认后端监听 `0.0.0.0:58370`（桌面版现在优先占用 58370）。
2. 手机与电脑都装 Tailscale 并登录同一账号；电脑上 `tailscale ip -4` 得到 `100.x.x.x`。
3. App 里填 `http://100.x.x.x:58370`，点「扫码」扫电脑端配对二维码（或在电脑端调 `/api/mobile/pair/code` 拿 6 位码手填）。
4. 配对成功后进入会话列表。

## 美术资源

Q 版芙宁娜素材取自 npm 包 `@react-shimeji/character-furina-27b463`（**MIT**，作者 CarbonNeuron），
从 1024×1024 spritesheet 切出 10 张 128px 帧并做透明裁边，存于 `res/drawable-nodpi/furina_*.png`。
素材版权归 miHoYo（原神）；本项目仅个人侧载使用，不对外分发 APK 中含角色素材的版本。

## 代码结构
```
app/src/main/java/com/misaka/furina/
├─ FurinaApp.kt             Application 入口
├─ MainActivity.kt          Compose 导航
├─ data/AppContainer.kt     token 存储 + OkHttp 接口（配对/会话/消息/SSE）
└─ ui/
   ├─ components/Furina.kt  芙宁娜卡通组件（头像/横幅/卡通按钮/列表行）
   ├─ pair/                 配对页 + 二维码扫描（CameraX + ML Kit）
   ├─ sessions/             会话列表
   └─ chat/                 聊天（SSE 流式）
```

## 安全约定
1. token 只存加密 SharedPreferences，不进日志、不进代码仓库。
2. 允许明文 HTTP 仅因为 Tailscale 隧道已加密；**不要**把 58370 直接暴露到公网。
3. 危险操作（启动/停止/命令执行）在电脑端有设备白名单校验（后续版本补）。

## 下一步（M4）
1. 断线重连后的消息补拉（`Last-Event-ID` / 时间游标）。
2. 通知点开直达对应会话（deep link）。
3. APK 体积优化：扫码换 Play Services 版 ML Kit；release 构建开 minify。
4. 前台服务在 Android 14 的 `dataSync` 类型与电池优化引导。

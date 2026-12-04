# Furina Agent · Android 客户端

Kotlin + Jetpack Compose 原生客户端，连接电脑端 `Furina Agent` 的 `/api/mobile/*`。
目标机型：一加 8T（Android 11+，minSdk 30）。

## 已完成（M1）
1. 工程骨架：Gradle KTS + Compose + Navigation。
2. 配对页：手填 `http://<Tailscale IP>:58370` + 6 位配对码，或扫二维码（`furina://pair?host=&port=&code=`）。
3. 会话列表：拉取 `/api/mobile/sessions`，点击进入。
4. 聊天页：加载历史 + 发送消息，SSE 逐字渲染（工具调用与结果以灰色小字插入）。
5. token 用 `EncryptedSharedPreferences` 存；不写日志。

## 怎么构建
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

## 代码结构
```
app/src/main/java/com/misaka/furina/
├─ FurinaApp.kt             Application 入口
├─ MainActivity.kt          Compose 导航
├─ data/AppContainer.kt     token 存储 + OkHttp 接口（配对/会话/消息/SSE）
└─ ui/
   ├─ pair/                 配对页 + 二维码扫描（CameraX + ML Kit）
   ├─ sessions/             会话列表
   └─ chat/                 聊天（SSE 流式）
```

## 安全约定
1. token 只存加密 SharedPreferences，不进日志、不进代码仓库。
2. 允许明文 HTTP 仅因为 Tailscale 隧道已加密；**不要**把 58370 直接暴露到公网。
3. 危险操作（启动/停止/命令执行）在电脑端有设备白名单校验（后续版本补）。

## 下一步（M2/M3）
1. 工具调用卡片（结构化展示，而不是灰色文本）。
2. 审批按钮（approve/deny）。
3. 前台服务 + WebSocket 事件推送 + 系统通知。
4. 断线重连与消息补拉。

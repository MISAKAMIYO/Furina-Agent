package com.misaka.furina.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.BadgedBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.misaka.furina.data.Api
import com.misaka.furina.data.AppContainer
import com.misaka.furina.data.MobileEvents
import com.misaka.furina.service.EventService
import com.misaka.furina.ui.components.CartoonButton
import com.misaka.furina.ui.components.CartoonRow
import com.misaka.furina.ui.components.Furina
import com.misaka.furina.ui.components.FurinaAvatar
import com.misaka.furina.ui.components.FurinaHero
import com.misaka.furina.ui.components.FurinaImage
import com.misaka.furina.ui.components.SectionTitle
import com.misaka.furina.ui.settings.BatteryGuideDialog
import com.misaka.furina.ui.settings.PairingSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class ImConv(val id: String, val peer: String, val title: String, val preview: String, val lastTs: Long, val unread: Int)
data class ImUser(val id: String, val nickname: String, val agent: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenAgentSessions: () -> Unit,
    onOpenIm: (String, String) -> Unit,
    onOpenMusic: () -> Unit = {},
    onOpenGomoku: () -> Unit = {},
    onOpenMemory: () -> Unit = {},
    onOpenComputer: () -> Unit = {},
    onOpenLikability: () -> Unit = {},
    onOpenImageGen: () -> Unit = {},
    onOpenTranslate: () -> Unit = {},
    onQuickChat: (String, String, String) -> Unit = { _, _, _ -> }
) {
    var tab by remember { mutableIntStateOf(0) }
    var connVersion by remember { mutableIntStateOf(0) }
    var unreadTotal by remember { mutableIntStateOf(0) }
    val titles = listOf("消息", "通讯录", "我")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp
            ) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = {
                        BadgedBox(badge = {
                            if (unreadTotal > 0) {
                                Badge(containerColor = MaterialTheme.colorScheme.error) {
                                    Text(
                                        if (unreadTotal > 99) "99+" else "$unreadTotal",
                                        color = MaterialTheme.colorScheme.onError,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }) { Icon(Icons.Default.Chat, contentDescription = null) }
                    },
                    label = { Text("消息") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Contacts, contentDescription = null) },
                    label = { Text("通讯录") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.Person, contentDescription = null) },
                    label = { Text("我") }
                )
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                0 -> ConversationsTab(
                    connVersion = connVersion,
                    onOpenAgentSessions = onOpenAgentSessions,
                    onOpenIm = onOpenIm,
                    onOpenMusic = onOpenMusic,
                    onOpenGomoku = onOpenGomoku,
                    onOpenMemory = onOpenMemory,
                    onOpenComputer = onOpenComputer,
                    onOpenLikability = onOpenLikability,
                    onOpenImageGen = onOpenImageGen,
                    onOpenTranslate = onOpenTranslate,
                    onQuickChat = onQuickChat,
                    onUnread = { unreadTotal = it },
                    onGotoSettings = { tab = 2 }
                )
                1 -> ContactsTab(connVersion, onOpenIm, onGotoSettings = { tab = 2 })
                else -> ProfileTab(
                    onPaired = { connVersion++ },
                    onDisconnected = { connVersion++ }
                )
            }
        }
    }
}

@Composable
private fun NotConnectedHint(onGotoSettings: () -> Unit, text: String) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        FurinaImage(Furina.sleep, 120.dp)
        Spacer(Modifier.height(12.dp))
        Text("还没连上电脑", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        CartoonButton("去「我」里连接", onClick = onGotoSettings, image = Furina.happy)
    }
}

@Composable
private fun ConversationsTab(
    connVersion: Int,
    onOpenAgentSessions: () -> Unit,
    onOpenIm: (String, String) -> Unit,
    onOpenMusic: () -> Unit,
    onOpenGomoku: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenComputer: () -> Unit,
    onOpenLikability: () -> Unit,
    onOpenImageGen: () -> Unit,
    onOpenTranslate: () -> Unit,
    onQuickChat: (String, String, String) -> Unit,
    onUnread: (Int) -> Unit,
    onGotoSettings: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<ImConv>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var quick by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }

    fun startQuickChat() {
        val text = quick.trim()
        if (text.isBlank() || creating) return
        creating = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Api.createSession(text.take(18)) } }
                .onSuccess { id ->
                    quick = ""
                    onQuickChat(id, text.take(18), text)
                }
                .onFailure { error = it.message ?: "新建会话失败" }
            creating = false
        }
    }

    suspend fun fetch(): List<ImConv> = withContext(Dispatchers.IO) {
        val arr = Api.imConversations()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ImConv(
                o.optString("id"),
                o.optString("peer"),
                o.optString("peer_name", o.optString("title", "对话")),
                o.optString("last_message"),
                (o.optDouble("last_ts", 0.0) * 1000).toLong(),
                o.optInt("unread", 0)
            )
        }
    }

    fun load() {
        scope.launch {
            runCatching { fetch() }
                .onSuccess {
                    items = it
                    loading = false
                    error = ""
                    onUnread(it.sumOf { c -> c.unread })
                }
                .onFailure { error = it.message ?: "加载失败"; loading = false }
        }
    }

    LaunchedEffect(connVersion) {
        if (!AppContainer.isPaired) {
            loading = false
            items = emptyList()
            onUnread(0)
            return@LaunchedEffect
        }
        MobileEvents.start()
        // 新消息由事件流即时刷新；15 秒兜底轮询应对断线/旧服务端
        val listener: (JSONObject) -> Unit = { ev ->
            if (ev.optString("type") == "message.new") load()
        }
        MobileEvents.addListener(listener)
        try {
            while (true) {
                runCatching { fetch() }.onSuccess {
                    items = it
                    error = ""
                    onUnread(it.sumOf { c -> c.unread })
                }
                kotlinx.coroutines.delay(15000)
            }
        } finally {
            MobileEvents.removeListener(listener)
        }
    }

    // 每次进入「消息」页（含从聊天页返回）都刷新：repeatOnLifecycle 会立刻执行一次，
    // 再在切回前台时执行，未读数就不会停在旧值上。
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (AppContainer.isPaired) load()
        }
    }

    if (!AppContainer.isPaired) {
        NotConnectedHint(onGotoSettings, "连接后这里会显示和电脑、其他手机的会话。")
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            FurinaHero(
                title = "你好呀，旅行者",
                subtitle = if (items.isEmpty()) "今天想做点什么？" else "有 ${items.size} 个会话在等你"
            )
        }

        // 快速对话：输入一句话直接开新会话并发送
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = quick,
                    onValueChange = { quick = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            if (creating) "正在开新会话…" else "直接和芙宁娜说点什么…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { startQuickChat() },
                            enabled = quick.isNotBlank() && !creating
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "发送",
                                tint = if (quick.isNotBlank()) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }
        }

        item {
            CartoonRow(
                title = "Furina Agent",
                subtitle = "电脑上的智能助手 · 工具 / 审批",
                onClick = onOpenAgentSessions,
                avatar = Furina.proud
            )
        }

        item {
            CartoonRow(
                title = "音乐播放器",
                subtitle = "手机播放电脑曲库 · 支持后台播放",
                onClick = onOpenMusic,
                avatar = Furina.cheer,
                trailing = { FurinaImage(Furina.hydro, 18.dp) }
            )
        }

        item {
            CartoonRow(
                title = "五子棋",
                subtitle = "和芙宁娜对弈一局",
                onClick = onOpenGomoku,
                avatar = Furina.shy,
                trailing = { FurinaImage(Furina.hydro, 18.dp) }
            )
        }

        item {
            CartoonRow(
                title = "记忆与知识库",
                subtitle = "看看她记住了什么",
                onClick = onOpenMemory,
                avatar = Furina.think,
                trailing = { FurinaImage(Furina.hydro, 18.dp) }
            )
        }

        item {
            CartoonRow(
                title = "电脑状态",
                subtitle = "系统占用 · 进程 · 一键截屏",
                onClick = onOpenComputer,
                avatar = Furina.proud,
                trailing = { FurinaImage(Furina.hydro, 18.dp) }
            )
        }

        item {
            CartoonRow(
                title = "好感度",
                subtitle = "看看现在有多亲近",
                onClick = onOpenLikability,
                avatar = Furina.shy,
                trailing = { FurinaImage(Furina.hydro, 18.dp) }
            )
        }

        item {
            CartoonRow(
                title = "图片生成",
                subtitle = "写提示词，电脑出图",
                onClick = onOpenImageGen,
                avatar = Furina.sing,
                trailing = { FurinaImage(Furina.hydro, 18.dp) }
            )
        }

        item {
            CartoonRow(
                title = "翻译",
                subtitle = "中英日韩俄法互译",
                onClick = onOpenTranslate,
                avatar = Furina.wave,
                trailing = { FurinaImage(Furina.hydro, 18.dp) }
            )
        }

        when {
            loading && items.isEmpty() -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            error.isNotBlank() && items.isEmpty() -> item {
                Column(Modifier.padding(24.dp)) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { load() }) { Text("重试") }
                }
            }
            items.isEmpty() -> item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    FurinaImage(Furina.think, 96.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "还没有会话，去「通讯录」找个人聊聊吧",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> {
                item { SectionTitle("最近会话") }
                items(items) { c ->
                    CartoonRow(
                        title = c.title,
                        subtitle = listOf(imTimeText(c.lastTs), c.preview.ifBlank { "（还没有消息）" })
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        onClick = { onOpenIm(c.id, c.title) },
                        avatar = Furina.wave,
                        trailing = {
                            if (c.unread > 0) {
                                Badge(containerColor = MaterialTheme.colorScheme.error) {
                                    Text(
                                        if (c.unread > 99) "99+" else "${c.unread}",
                                        color = MaterialTheme.colorScheme.onError
                                    )
                                }
                            } else {
                                FurinaImage(Furina.hydro, 18.dp)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactsTab(connVersion: Int, onOpenIm: (String, String) -> Unit, onGotoSettings: () -> Unit) {
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<ImUser>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }

    fun load() {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val arr = Api.imUsers()
                    (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        ImUser(o.optString("id"), o.optString("nickname"), o.optBoolean("agent"))
                    }
                }
            }.onSuccess { users = it; loading = false; error = "" }
                .onFailure { error = it.message ?: "加载失败"; loading = false }
        }
    }

    LaunchedEffect(connVersion) {
        if (AppContainer.isPaired) load() else { loading = false; users = emptyList() }
    }

    if (!AppContainer.isPaired) {
        NotConnectedHint(onGotoSettings, "连接后这里会列出同一局域网里的其他设备。")
        return
    }

    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        error.isNotBlank() -> Column(Modifier.padding(24.dp)) {
            Text(error, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { load() }) { Text("重试") }
        }
        else -> LazyColumn(
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FurinaImage(Furina.sing, 56.dp)
                    Column(Modifier.padding(start = 10.dp)) {
                        Text("通讯录", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "点一下就能开始聊天",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            items(users) { u ->
                CartoonRow(
                    title = u.nickname,
                    subtitle = if (u.agent) "内置助手" else "局域网设备",
                    onClick = {
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { Api.imCreateConversation(u.id) } }
                                .onSuccess { conv -> onOpenIm(conv.optString("id"), u.nickname) }
                        }
                    },
                    avatar = if (u.agent) Furina.proud else Furina.happy
                )
            }
        }
    }
}

@Composable
private fun ProfileTab(onPaired: () -> Unit, onDisconnected: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var nickname by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var showBattery by remember { mutableStateOf(false) }
    var bgPush by remember { mutableStateOf(AppContainer.prefs.getBoolean("bg_push", true)) }

    LaunchedEffect(Unit) {
        if (AppContainer.isPaired) {
            runCatching { withContext(Dispatchers.IO) { Api.imMe() } }
                .onSuccess { nickname = it.optString("nickname") }
        }
    }

    if (showBattery) BatteryGuideDialog(onClose = { showBattery = false })

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FurinaAvatar(84.dp)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(
                        nickname.ifBlank { "旅行者" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (AppContainer.isPaired) "已连接 ${AppContainer.baseUrl}" else "未连接电脑",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item { PairingSection(onPaired = {
            onPaired()
            runCatching { EventService.Controller.start(ctx) }
        }) }

        if (AppContainer.isPaired) {
            item {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it.take(24) },
                    label = { Text("昵称（其他人看到的名字）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CartoonButton("保存昵称", {
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { Api.imRegister(nickname) } }
                                .onSuccess { status = "昵称已保存" }
                                .onFailure { status = it.message ?: "保存失败" }
                        }
                    }, image = Furina.happy, imageSize = 28.dp)

                    CartoonButton("后台保活", { showBattery = true }, image = Furina.think, imageSize = 28.dp)
                }
            }
            item {
                CartoonButton(
                    if (bgPush) "后台推送：开" else "后台推送：关",
                    {
                        bgPush = !bgPush
                        AppContainer.prefs.edit().putBoolean("bg_push", bgPush).apply()
                        if (bgPush) runCatching { EventService.Controller.start(ctx) }
                        else EventService.Controller.stop(ctx)
                    },
                    image = if (bgPush) Furina.cheer else Furina.sleep,
                    imageSize = 28.dp
                )
            }
        }

        if (status.isNotBlank()) {
            item { Text(status, style = MaterialTheme.typography.bodySmall) }
        }

        item {
            Text(
                "手机端只保存连接信息（地址 + 设备 token），聊天记录在电脑端。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 会话时间：今天显示时刻，昨天显示「昨天」，更早显示月日。 */
private fun imTimeText(ts: Long): String {
    if (ts <= 0) return ""
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = ts }
    fun sameDay(a: java.util.Calendar, b: java.util.Calendar) =
        a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
            a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    val fmt = java.text.SimpleDateFormat("", java.util.Locale.getDefault())
    if (sameDay(now, then)) {
        fmt.applyPattern("HH:mm")
        return fmt.format(then.time)
    }
    val yesterday = (now.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
    if (sameDay(yesterday, then)) return "昨天"
    fmt.applyPattern(if (then.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)) "M月d日" else "yyyy/M/d")
    return fmt.format(then.time)
}

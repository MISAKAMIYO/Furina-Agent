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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.misaka.furina.data.Api
import com.misaka.furina.data.AppContainer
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

data class ImConv(val id: String, val peer: String, val title: String, val preview: String, val lastTs: Long)
data class ImUser(val id: String, val nickname: String, val agent: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenAgentSessions: () -> Unit, onOpenIm: (String, String) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var connVersion by remember { mutableIntStateOf(0) }
    val titles = listOf("消息", "通讯录", "我")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Chat, contentDescription = null) },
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
                0 -> ConversationsTab(connVersion, onOpenAgentSessions, onOpenIm) { tab = 2 }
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
    onGotoSettings: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<ImConv>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }

    suspend fun fetch(): List<ImConv> = withContext(Dispatchers.IO) {
        val arr = Api.imConversations()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ImConv(
                o.optString("id"),
                o.optString("peer"),
                o.optString("peer_name", o.optString("title", "对话")),
                o.optString("last_message"),
                (o.optDouble("last_ts", 0.0) * 1000).toLong()
            )
        }
    }

    fun load() {
        scope.launch {
            runCatching { fetch() }
                .onSuccess { items = it; loading = false; error = "" }
                .onFailure { error = it.message ?: "加载失败"; loading = false }
        }
    }

    LaunchedEffect(connVersion) {
        if (!AppContainer.isPaired) {
            loading = false
            items = emptyList()
            return@LaunchedEffect
        }
        load()
        while (true) {
            kotlinx.coroutines.delay(5000)
            runCatching { fetch() }.onSuccess { items = it; error = "" }
        }
    }

    if (!AppContainer.isPaired) {
        NotConnectedHint(onGotoSettings, "连接后这里会显示和电脑、其他手机的会话。")
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            FurinaHero(
                title = "你好呀，旅行者",
                subtitle = if (items.isEmpty()) "今天想做点什么？" else "有 ${items.size} 个会话在等你"
            )
        }

        item {
            CartoonRow(
                title = "Furina Agent",
                subtitle = "电脑上的智能助手 · 工具 / 审批",
                onClick = onOpenAgentSessions,
                avatar = Furina.proud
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
                        subtitle = c.preview.ifBlank { "（还没有消息）" },
                        onClick = { onOpenIm(c.id, c.title) },
                        avatar = Furina.wave,
                        trailing = {
                            FurinaImage(Furina.hydro, 18.dp)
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
        contentPadding = PaddingValues(16.dp),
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

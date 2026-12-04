package com.misaka.furina.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import com.misaka.furina.data.AppContainer
import com.misaka.furina.service.EventService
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
        topBar = { TopAppBar(title = { Text(titles[tab]) }) },
        bottomBar = {
            NavigationBar {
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
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("未连接电脑", style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onGotoSettings, modifier = Modifier.padding(top = 12.dp)) { Text("去「我」里连接") }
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
        // 每 5 秒静默刷新一次（新消息/新会话）
        while (true) {
            kotlinx.coroutines.delay(5000)
            runCatching { fetch() }.onSuccess { items = it; error = "" }
        }
    }

    if (!AppContainer.isPaired) {
        NotConnectedHint(onGotoSettings, "连接后这里会显示和电脑、其他手机的会话。")
        return
    }

    Column(Modifier.fillMaxSize()) {
        Card(Modifier.fillMaxWidth().padding(12.dp).clickable { onOpenAgentSessions() }) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar("A", Color(0xFF1E6FBF))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Furina Agent", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "电脑上的智能助手 · 工具/审批",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text("›", style = MaterialTheme.typography.headlineSmall)
            }
        }

        when {
            loading && items.isEmpty() -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error.isNotBlank() && items.isEmpty() -> Column(Modifier.padding(24.dp)) {
                Text(error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { load() }) { Text("重试") }
            }
            items.isEmpty() -> Text(
                "还没有会话。去「通讯录」选一个人开始聊天。",
                Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyMedium
            )
            else -> LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
                items(items) { c ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onOpenIm(c.id, c.title) }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(c.title.take(1), Color(0xFF7EC8E3))
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(c.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    c.preview.ifBlank { "（还没有消息）" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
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
        else -> LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
            items(users) { u ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { Api.imCreateConversation(u.id) } }
                            .onSuccess { conv -> onOpenIm(conv.optString("id"), u.nickname) }
                    }
                }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(u.nickname.take(1), if (u.agent) Color(0xFF1E6FBF) else Color(0xFF7EC8E3))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(u.nickname, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (u.agent) "内置助手" else "局域网设备",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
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

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PairingSection(onPaired = {
            onPaired()
            runCatching { EventService.Controller.start(ctx) }
        })

        if (AppContainer.isPaired) {
            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it.take(24) },
                label = { Text("昵称（其他人看到的名字）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Button(onClick = {
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { Api.imRegister(nickname) } }
                        .onSuccess { status = "昵称已保存" }
                        .onFailure { status = it.message ?: "保存失败" }
                }
            }) { Text("保存昵称") }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { showBattery = true }) { Text("后台保活") }
                OutlinedButton(onClick = {
                    bgPush = !bgPush
                    AppContainer.prefs.edit().putBoolean("bg_push", bgPush).apply()
                    if (bgPush) runCatching { EventService.Controller.start(ctx) }
                    else EventService.Controller.stop(ctx)
                }) { Text(if (bgPush) "后台推送：开" else "后台推送：关") }
            }
        }

        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)

        Text(
            "手机端只保存连接信息（地址 + 设备 token），聊天记录在电脑端。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Avatar(text: String, color: Color) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center
    ) {
        Text(text.ifBlank { "?" }, color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}

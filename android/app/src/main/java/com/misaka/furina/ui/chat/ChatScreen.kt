package com.misaka.furina.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import com.misaka.furina.ui.components.ChatBubble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 聊天列表里的一条内容：文本 / 过程组 / 审批卡 / 提示。 */
sealed interface ChatItem {
    data class User(val text: String) : ChatItem
    data class Assistant(val text: String) : ChatItem
    data class Tool(
        val callId: String,
        val name: String,
        val args: String,
        val status: String,   // running / ok / failed
        val preview: String
    )
    data class Process(
        val tools: List<Tool>,
        val running: Boolean,
        val startedAt: Long,
        val elapsedMs: Long,
        val expanded: Boolean
    ) : ChatItem
    data class Approval(val id: String, val title: String, val detail: String, val decided: String) : ChatItem
    data class Notice(val text: String) : ChatItem
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(sessionId: String, rawTitle: String, onBack: () -> Unit, initialText: String = "") {
    val title = java.net.URLDecoder.decode(rawTitle, "UTF-8")
    val scope = rememberCoroutineScope()
    val items = remember { mutableStateListOf<ChatItem>() }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var searchLoading by remember { mutableStateOf(false) }
    var initialSent by remember { mutableStateOf(false) }
    val pending = remember { mutableStateListOf<String>() }
    // 服务端事件游标：断线 / 重进页面时从这里续传，不重复渲染已展示的内容
    var lastSeq by remember { mutableIntStateOf(0) }
    // 「立即发送」主动打断时，别把连接被取消误报成断线
    var cancelRequested by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val ctx = LocalContext.current
    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) input = (input + " " + spoken).trim()
        }
    }

    fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "说话…")
        }
        runCatching { speechLauncher.launch(intent) }
    }

    fun findAssistantIndex(): Int = items.indexOfLast { it is ChatItem.Assistant }

    fun appendAssistant(delta: String) {
        val i = findAssistantIndex()
        if (i < 0) return
        val cur = items[i] as ChatItem.Assistant
        items[i] = cur.copy(text = cur.text + delta)
    }

    fun addTool(tool: ChatItem.Tool) {
        val last = items.lastOrNull()
        if (last is ChatItem.Process && last.running) {
            items[items.lastIndex] = last.copy(tools = last.tools + tool)
        } else {
            items.add(ChatItem.Process(listOf(tool), running = true, startedAt = System.currentTimeMillis(), elapsedMs = 0, expanded = false))
        }
    }

    fun updateTool(callId: String, status: String, preview: String) {
        val pi = items.indexOfLast { it is ChatItem.Process }
        if (pi < 0) return
        val proc = items[pi] as ChatItem.Process
        val ti = proc.tools.indexOfLast { callId.isBlank() || it.callId == callId }
        if (ti < 0) return
        val tools = proc.tools.toMutableList()
        tools[ti] = tools[ti].copy(status = status, preview = preview)
        items[pi] = proc.copy(tools = tools)
    }

    fun finishProcess() {
        val pi = items.indexOfLast { it is ChatItem.Process }
        if (pi < 0) return
        val proc = items[pi] as ChatItem.Process
        items[pi] = proc.copy(running = false, elapsedMs = System.currentTimeMillis() - proc.startedAt)
    }

    /** 追加审批卡；同一请求只显示一张（SSE 与补拉可能同时命中）。 */
    fun addApproval(approval: ChatItem.Approval) {
        if (items.any { it is ChatItem.Approval && it.id == approval.id }) return
        finishProcess()
        items.add(approval)
    }

    /** 处理一条流式事件：新发消息、断线续传、重进页面回放都走这里。 */
    fun handleEvent(event: String, data: JSONObject) {
        val seq = data.optInt("seq", 0)
        if (seq > lastSeq) lastSeq = seq
        when (event) {
            "chunk" -> appendAssistant(data.optString("text"))
            "tool_call" -> addTool(
                ChatItem.Tool(
                    callId = data.optString("call_id"),
                    name = data.optString("name"),
                    args = data.opt("args")?.toString().orEmpty(),
                    status = "running",
                    preview = ""
                )
            )
            "tool_result" -> updateTool(
                data.optString("call_id"),
                if (data.optBoolean("success", true)) "ok" else "failed",
                data.optString("preview", data.optString("output")).take(400)
            )
            "approval_request" -> addApproval(
                ChatItem.Approval(
                    id = data.optString("id"),
                    title = data.optString("permission", "需要授权") + " · " + data.optString("target"),
                    detail = data.optString("detail", data.optString("reason")),
                    decided = ""
                )
            )
            "done" -> {
                finishProcess()
                val i = findAssistantIndex()
                if (i >= 0 && (items[i] as ChatItem.Assistant).text.isBlank()) {
                    val content = data.optString("content", "")
                    if (content.isNotBlank()) items[i] = ChatItem.Assistant(content)
                }
            }
            "error" -> items.add(ChatItem.Notice("错误：" + data.optString("message")))
        }
    }

    /** 事件统一回主线程渲染。 */
    fun emit(event: String, data: JSONObject) {
        scope.launch(Dispatchers.Main) { handleEvent(event, data) }
    }

    fun sendNow(text: String) {
        sending = true
        cancelRequested = false
        lastSeq = 0
        items.add(ChatItem.User(text))
        items.add(ChatItem.Assistant(""))

        scope.launch(Dispatchers.IO) {
            val failure = runCatching { Api.sendStream(sessionId, text) { e, d -> emit(e, d) } }.exceptionOrNull()
            if (failure != null && !cancelRequested) {
                // 网络抖动 / 锁屏断流：生成仍在服务端跑，就续传接上，别让回复凭空消失
                val stillRunning = runCatching { Api.runState(sessionId).optBoolean("running") }.getOrDefault(false)
                if (stillRunning) {
                    scope.launch(Dispatchers.Main) { items.add(ChatItem.Notice("连接中断，正在重连…")) }
                    val again = runCatching { Api.chatStream(sessionId, lastSeq) { e, d -> emit(e, d) } }.exceptionOrNull()
                    if (again != null) {
                        val msg = again.message ?: "连接关闭"
                        scope.launch(Dispatchers.Main) { items.add(ChatItem.Notice("已中断：" + msg)) }
                    }
                } else {
                    val msg = failure.message ?: "连接关闭"
                    scope.launch(Dispatchers.Main) { items.add(ChatItem.Notice("已中断：" + msg)) }
                }
            }
            scope.launch(Dispatchers.Main) {
                finishProcess()
                sending = false
                // 队列里还有消息 → 自动发下一条
                if (pending.isNotEmpty()) {
                    val next = pending.removeAt(0)
                    sendNow(next)
                }
            }
        }
    }

    fun submit() {
        val text = input.trim()
        if (text.isEmpty()) return
        input = ""
        if (sending) {
            pending.add(text)   // 生成中 → 排队
        } else {
            sendNow(text)
        }
    }

    /** 「立即发送」：打断当前生成，把这条插到队首。 */
    fun sendImmediately() {
        val text = input.trim()
        if (text.isEmpty()) return
        input = ""
        if (!sending) { sendNow(text); return }
        cancelRequested = true
        pending.add(0, text)
        scope.launch(Dispatchers.IO) { runCatching { Api.interrupt(sessionId) } }
        Api.cancelCurrent()
    }

    fun decide(approval: ChatItem.Approval, allow: Boolean) {
        val idx = items.indexOfFirst { it is ChatItem.Approval && it.id == approval.id }
        if (idx < 0) return
        items[idx] = approval.copy(decided = if (allow) "allow" else "deny")
        scope.launch(Dispatchers.IO) {
            runCatching { Api.decideApproval(approval.id, allow) }
                .onFailure { e ->
                    scope.launch(Dispatchers.Main) { items.add(ChatItem.Notice("审批失败：" + (e.message ?: ""))) }
                }
        }
    }

    LaunchedEffect(sessionId) {
        runCatching { withContext(Dispatchers.IO) { Api.messages(sessionId) } }
            .onSuccess { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    when (o.optString("role")) {
                        "user" -> items.add(ChatItem.User(o.optString("content")))
                        "assistant" -> if (o.optString("content").isNotBlank()) {
                            items.add(ChatItem.Assistant(o.optString("content")))
                        }
                        "tool_call" -> addTool(
                            ChatItem.Tool(
                                o.optString("call_id"),
                                o.optString("name"),
                                o.optString("args"),
                                "ok",
                                o.optString("output").take(300)
                            )
                        )
                    }
                }
            }
        // 从通知点进来 / 离开后再回来：原 SSE 不在这块 UI 上，
        // 补拉服务端仍挂起的审批，恢复「拒绝 / 允许一次」卡片。
        runCatching { withContext(Dispatchers.IO) { Api.pendingApprovals(sessionId) } }
            .onSuccess { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    addApproval(
                        ChatItem.Approval(
                            id = o.optString("id"),
                            title = o.optString("permission", "需要授权") + " · " + o.optString("target"),
                            detail = o.optString("detail", o.optString("reason")),
                            decided = ""
                        )
                    )
                }
            }
        // 之前退出去时生成还在跑：服务端没被打断，这里从头回放事件接上，
        // 别让用户看到「只有自己那条消息、回复不见了」。
        val runState = runCatching { withContext(Dispatchers.IO) { Api.runState(sessionId) } }.getOrNull()
        if (runState?.optBoolean("running") == true) {
            items.add(ChatItem.Assistant(""))
            sending = true
            lastSeq = 0
            val err = runCatching {
                withContext(Dispatchers.IO) { Api.chatStream(sessionId, 0) { e, d -> emit(e, d) } }
            }.exceptionOrNull()
            if (err != null) items.add(ChatItem.Notice("恢复中断：" + (err.message ?: "连接关闭")))
            finishProcess()
            sending = false
        }
        // 首页「快速对话」带过来的第一句话：历史加载完后自动发出去
        if (!initialSent && initialText.isNotBlank()) {
            initialSent = true
            sendNow(initialText)
        }
    }

    // 搜索面板：输入关键字后延时搜索当前会话
    LaunchedEffect(searching, query) {
        if (!searching) return@LaunchedEffect
        if (query.isBlank()) {
            searchResults = emptyList()
            searchLoading = false
            return@LaunchedEffect
        }
        searchLoading = true
        delay(300)
        runCatching { withContext(Dispatchers.IO) { Api.searchMessages(query.trim(), sessionId) } }
            .onSuccess { arr ->
                searchResults = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }
        searchLoading = false
    }

    // 流式输出时跟随到底部；用户往上翻看历史时不打扰
    val lastAssistantText by remember {
        derivedStateOf { (items.lastOrNull() as? ChatItem.Assistant)?.text }
    }
    LaunchedEffect(items.size, lastAssistantText) {
        if (items.isEmpty()) return@LaunchedEffect
        val info = listState.layoutInfo
        val lastVisible = info.visibleItemsInfo.lastOrNull()
        val nearBottom = lastVisible == null || lastVisible.index >= info.totalItemsCount - 2
        if (nearBottom) listState.scrollToItem(items.size - 1)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            searching = !searching
                            query = ""
                            searchResults = emptyList()
                        }) {
                            Icon(Icons.Default.Search, contentDescription = "搜索聊天记录")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                )
            }
        },
        bottomBar = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                if (pending.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "排队 ${pending.size} 条：" + pending.first().take(30),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = {
                            scope.launch(Dispatchers.IO) { runCatching { Api.interrupt(sessionId) } }
                            Api.cancelCurrent()
                        }) { Text("立即发送") }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    TextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                                RoundedCornerShape(24.dp)
                            ),
                        placeholder = {
                            Text(
                                if (sending) "生成中…发消息会排队" else "发消息…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                        },
                        maxLines = 5,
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
                            IconButton(onClick = { startVoiceInput() }) {
                                Icon(
                                    Icons.Default.Mic,
                                    contentDescription = "语音输入",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    )
                    if (sending && input.isNotBlank()) {
                        IconButton(onClick = { sendImmediately() }) {
                            Icon(Icons.Default.FlashOn, contentDescription = "立即发送")
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(
                        onClick = { submit() },
                        enabled = input.isNotBlank(),
                        modifier = Modifier.size(44.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "发送",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    ) { pad ->
        if (searching) {
            ChatSearchPanel(
                modifier = Modifier.fillMaxSize().padding(pad),
                query = query,
                onQueryChange = { query = it },
                loading = searchLoading,
                results = searchResults,
                onClose = {
                    searching = false
                    query = ""
                    searchResults = emptyList()
                },
                onPick = {
                    searching = false
                    val needle = query.trim()
                    val index = items.indexOfFirst { itemText(it).contains(needle, ignoreCase = true) }
                    if (index >= 0) scope.launch { listState.animateScrollToItem(index) }
                    query = ""
                    searchResults = emptyList()
                }
            )
            return@Scaffold
        }
        Box(Modifier.fillMaxSize().padding(pad)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items.size) { index ->
                    when (val item = items[index]) {
                        is ChatItem.User -> ChatBubble(item.text, mine = true)
                        is ChatItem.Assistant -> ChatBubble(
                            item.text,
                            mine = false,
                            markdown = true
                        )
                        is ChatItem.Notice -> Box(
                            Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                item.text,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        is ChatItem.Approval -> ApprovalCard(
                            item,
                            onAllow = { decide(item, true) },
                            onDeny = { decide(item, false) }
                        )
                        is ChatItem.Process -> ProcessCard(
                            item,
                            onToggle = {
                                val i = items.indexOf(item)
                                if (i >= 0) items[i] = item.copy(expanded = !item.expanded)
                            }
                        )
                    }
                }
            }
            val showJump by remember { derivedStateOf { listState.canScrollForward } }
            if (showJump && items.isNotEmpty()) {
                FilledIconButton(
                    onClick = { scope.launch { listState.animateScrollToItem(items.size - 1) } },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp)
                        .size(38.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "回到底部",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ProcessCard(process: ChatItem.Process, onToggle: () -> Unit) {
    val summary = if (process.running) {
        "运行中 · ${process.tools.size} 个工具"
    } else {
        val secs = (process.elapsedMs / 1000).coerceAtLeast(0)
        "已执行 ${process.tools.size} 个工具 · ${secs}s"
    }
    Column(Modifier.fillMaxWidth().padding(start = 36.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (process.expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null
            )
            Text(summary, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (process.running) {
                CircularProgressIndicator(Modifier.padding(start = 8.dp), strokeWidth = 2.dp)
            }
        }
        if (process.expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                process.tools.forEach { ToolCard(it) }
            }
        }
    }
}

@Composable
private fun ToolCard(tool: ChatItem.Tool) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (tool.status) {
                        "running" -> "▶ "
                        "ok" -> "✓ "
                        else -> "✕ "
                    },
                    style = MaterialTheme.typography.titleSmall
                )
                Text(tool.name, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace)
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            when (tool.status) {
                                "running" -> "运行中"
                                "ok" -> "完成"
                                else -> "失败"
                            }
                        )
                    }
                )
            }
            if (tool.args.isNotBlank() && tool.args != "{}") {
                Text(
                    tool.args,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (tool.preview.isNotBlank()) {
                Text(
                    tool.preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ApprovalCard(item: ChatItem.Approval, onAllow: () -> Unit, onDeny: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth().padding(start = 36.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("需要授权", style = MaterialTheme.typography.titleSmall)
            Text(item.title, style = MaterialTheme.typography.bodyMedium)
            if (item.detail.isNotBlank()) {
                Text(item.detail, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            if (item.decided.isEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDeny) { Text("拒绝") }
                    OutlinedButton(onClick = onAllow) { Text("允许一次") }
                }
            } else {
                Text(if (item.decided == "allow") "已允许" else "已拒绝", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun itemText(item: ChatItem): String = when (item) {
    is ChatItem.User -> item.text
    is ChatItem.Assistant -> item.text
    else -> ""
}

/** 聊天记录搜索面板：结果点击后回到消息列表并滚动到那条消息。 */
@Composable
private fun ChatSearchPanel(
    modifier: Modifier,
    query: String,
    onQueryChange: (String) -> Unit,
    loading: Boolean,
    results: List<JSONObject>,
    onClose: () -> Unit,
    onPick: (JSONObject) -> Unit
) {
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text("搜索这个会话的消息…", style = MaterialTheme.typography.bodyMedium)
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary
                )
            )
            TextButton(onClick = onClose) { Text("取消") }
        }
        when {
            loading -> Box(
                Modifier.fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }

            results.isEmpty() -> Box(
                Modifier.fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (query.isBlank()) "输入关键字搜索这个会话的历史消息" else "没有找到匹配的消息",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(results.size) { index ->
                    val hit = results[index]
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onPick(hit) }
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (hit.optString("role") == "user") "我" else "芙宁娜",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                hit.optString("time").take(16).replace("T", " "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            hit.optString("content"),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

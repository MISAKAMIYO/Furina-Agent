package com.misaka.furina.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import com.misaka.furina.ui.components.Furina
import com.misaka.furina.ui.components.FurinaAvatar
import kotlinx.coroutines.Dispatchers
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
fun ChatScreen(sessionId: String, rawTitle: String, onBack: () -> Unit) {
    val title = java.net.URLDecoder.decode(rawTitle, "UTF-8")
    val scope = rememberCoroutineScope()
    val items = remember { mutableStateListOf<ChatItem>() }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val pending = remember { mutableStateListOf<String>() }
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

    fun sendNow(text: String) {
        sending = true
        items.add(ChatItem.User(text))
        items.add(ChatItem.Assistant(""))

        scope.launch(Dispatchers.IO) {
            runCatching {
                Api.sendStream(sessionId, text) { event, data ->
                    scope.launch(Dispatchers.Main) {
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
                            "approval_request" -> {
                                finishProcess()
                                items.add(
                                    ChatItem.Approval(
                                        id = data.optString("id"),
                                        title = data.optString("permission", "需要授权") + " · " + data.optString("target"),
                                        detail = data.optString("detail", data.optString("reason")),
                                        decided = ""
                                    )
                                )
                            }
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
                }
            }.onFailure { e ->
                scope.launch(Dispatchers.Main) { items.add(ChatItem.Notice("已中断：" + (e.message ?: "连接关闭"))) }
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
    }

    LaunchedEffect(items.size) {
        if (items.isNotEmpty()) listState.animateScrollToItem(items.size - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().imePadding()) {
                if (pending.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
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
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(if (sending) "生成中…发消息会排队" else "发消息…") },
                        maxLines = 4
                    )
                    IconButton(onClick = { startVoiceInput() }) {
                        Icon(Icons.Default.Mic, contentDescription = "语音输入")
                    }
                    IconButton(onClick = { submit() }, enabled = input.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
                    }
                    if (sending) {
                        IconButton(onClick = { sendImmediately() }, enabled = input.isNotBlank()) {
                            Icon(Icons.Default.FlashOn, contentDescription = "立即发送")
                        }
                    }
                }
            }
        }
    ) { pad ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items.size) { index ->
                when (val item = items[index]) {
                    is ChatItem.User -> Bubble(item.text, mine = true)
                    is ChatItem.Assistant -> Bubble(item.text.ifBlank { "…" }, mine = false)
                    is ChatItem.Notice -> Text(
                        item.text,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
    }
}

@Composable
private fun Bubble(text: String, mine: Boolean) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!mine) {
            FurinaAvatar(30.dp, Furina.avatar)
            androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        }
        Box(
            Modifier
                .widthIn(max = 320.dp)
                .background(
                    if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    RoundedCornerShape(14.dp)
                )
                .padding(12.dp)
        ) {
            Text(
                text,
                color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium
            )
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
    Column(Modifier.fillMaxWidth()) {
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
        modifier = Modifier.fillMaxWidth()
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

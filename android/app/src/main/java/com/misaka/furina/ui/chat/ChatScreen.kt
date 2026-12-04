package com.misaka.furina.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 聊天列表里的一条内容：文本 / 工具卡 / 审批卡 / 提示。 */
sealed interface ChatItem {
    data class User(val text: String) : ChatItem
    data class Assistant(val text: String) : ChatItem
    data class Tool(
        val callId: String,
        val name: String,
        val args: String,
        val status: String,   // running / ok / failed
        val preview: String
    ) : ChatItem
    data class Approval(
        val id: String,
        val title: String,
        val detail: String,
        val decided: String  // "" / allow / deny
    ) : ChatItem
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
    val listState = rememberLazyListState()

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
                        "tool_call" -> items.add(
                            ChatItem.Tool(
                                callId = o.optString("call_id"),
                                name = o.optString("name"),
                                args = o.optString("args"),
                                status = "ok",
                                preview = o.optString("output").take(300)
                            )
                        )
                    }
                }
            }
    }

    LaunchedEffect(items.size) {
        if (items.isNotEmpty()) listState.animateScrollToItem(items.size - 1)
    }

    fun findAssistantIndex(): Int = items.indexOfLast { it is ChatItem.Assistant }

    fun send() {
        val text = input.trim()
        if (text.isEmpty() || sending) return
        input = ""
        sending = true
        items.add(ChatItem.User(text))
        items.add(ChatItem.Assistant(""))

        scope.launch(Dispatchers.IO) {
            runCatching {
                Api.sendStream(sessionId, text) { event, data ->
                    scope.launch(Dispatchers.Main) {
                        when (event) {
                            "chunk" -> {
                                val i = findAssistantIndex()
                                if (i >= 0) {
                                    val cur = items[i] as ChatItem.Assistant
                                    items[i] = cur.copy(text = cur.text + data.optString("text"))
                                }
                            }
                            "tool_call" -> items.add(
                                ChatItem.Tool(
                                    callId = data.optString("call_id"),
                                    name = data.optString("name"),
                                    args = data.opt("args")?.toString().orEmpty(),
                                    status = "running",
                                    preview = ""
                                )
                            )
                            "tool_result" -> {
                                val callId = data.optString("call_id")
                                val idx = items.indexOfLast {
                                    it is ChatItem.Tool && (callId.isBlank() || it.callId == callId)
                                }
                                if (idx >= 0) {
                                    val cur = items[idx] as ChatItem.Tool
                                    items[idx] = cur.copy(
                                        status = if (data.optBoolean("success", true)) "ok" else "failed",
                                        preview = data.optString("preview", data.optString("output")).take(400)
                                    )
                                }
                            }
                            "approval_request" -> items.add(
                                ChatItem.Approval(
                                    id = data.optString("id"),
                                    title = data.optString("permission", "需要授权") + " · " + data.optString("target"),
                                    detail = data.optString("detail", data.optString("reason")),
                                    decided = ""
                                )
                            )
                            "reasoning" -> {
                                if (items.none { it is ChatItem.Notice }) {
                                    items.add(ChatItem.Notice("思考中…"))
                                }
                            }
                            "done" -> {
                                items.removeAll { it is ChatItem.Notice }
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
                scope.launch(Dispatchers.Main) { items.add(ChatItem.Notice("发送失败：" + (e.message ?: ""))) }
            }
            scope.launch(Dispatchers.Main) { sending = false }
        }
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
            Row(
                Modifier.fillMaxWidth().padding(12.dp).imePadding(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("发消息…") },
                    maxLines = 4
                )
                IconButton(onClick = { send() }, enabled = !sending) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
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
                    is ChatItem.Tool -> ToolCard(item)
                    is ChatItem.Approval -> ApprovalCard(item, onAllow = { decide(item, true) }, onDeny = { decide(item, false) })
                }
            }
        }
    }
}

@Composable
private fun Bubble(text: String, mine: Boolean) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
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
private fun ToolCard(tool: ChatItem.Tool) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (tool.status == "running") {
                    CircularProgressIndicator(Modifier.padding(end = 8.dp), strokeWidth = 2.dp)
                } else {
                    Text(if (tool.status == "ok") "✓ " else "✕ ", style = MaterialTheme.typography.titleSmall)
                }
                Text(tool.name, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace)
                AssistChip(
                    onClick = {},
                    label = { Text(if (tool.status == "running") "运行中" else if (tool.status == "ok") "完成" else "失败") }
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
                Text(
                    item.detail,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.decided.isEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDeny) { Text("拒绝") }
                    OutlinedButton(onClick = onAllow) { Text("允许一次") }
                }
            } else {
                Text(
                    if (item.decided == "allow") "已允许" else "已拒绝",
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

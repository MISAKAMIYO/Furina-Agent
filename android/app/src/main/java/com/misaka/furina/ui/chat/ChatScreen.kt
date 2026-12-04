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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class ChatMessage(val role: String, val text: String, val kind: String = "text")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(sessionId: String, rawTitle: String, onBack: () -> Unit) {
    val title = java.net.URLDecoder.decode(rawTitle, "UTF-8")
    val scope = rememberCoroutineScope()
    val messages = remember { mutableStateListOf<ChatMessage>() }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // 打开时加载历史
    LaunchedEffect(sessionId) {
        runCatching {
            withContext(Dispatchers.IO) { Api.messages(sessionId) }
        }.onSuccess { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val role = o.optString("role", "assistant")
                val text = o.optString("content", "")
                if (role == "tool_call") {
                    messages.add(ChatMessage("tool", "[工具] ${o.optString("name", "")}", "tool"))
                } else if (text.isNotBlank()) {
                    messages.add(ChatMessage(role, text))
                }
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    fun send() {
        val text = input.trim()
        if (text.isEmpty() || sending) return
        input = ""
        sending = true
        messages.add(ChatMessage("user", text))
        val assistantIndex = messages.size
        messages.add(ChatMessage("assistant", ""))

        scope.launch(Dispatchers.IO) {
            runCatching {
                Api.sendStream(sessionId, text) { event, data ->
                    val append = when (event) {
                        "chunk" -> data.optString("text", "")
                        "reasoning" -> ""
                        "tool_call" -> "\n[工具] " + data.optString("name", "") + "\n"
                        "tool_result" -> "\n[结果] " + data.optString("preview", "").take(200) + "\n"
                        else -> ""
                    }
                    if (append.isNotEmpty()) {
                        // 回调在 IO 线程，切回主线程更新
                        scope.launch(Dispatchers.Main) {
                            val cur = messages[assistantIndex]
                            messages[assistantIndex] = cur.copy(text = cur.text + append)
                        }
                    }
                }
            }.onFailure { e ->
                scope.launch(Dispatchers.Main) {
                    val cur = messages[assistantIndex]
                    messages[assistantIndex] = cur.copy(text = cur.text + "\n[错误] ${e.message}")
                }
            }
            scope.launch(Dispatchers.Main) { sending = false }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1) },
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
            items(messages) { m ->
                val mine = m.role == "user"
                Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                    Box(
                        Modifier
                            .widthIn(max = 320.dp)
                            .background(
                                if (mine) MaterialTheme.colorScheme.primary
                                else if (m.kind == "tool") MaterialTheme.colorScheme.surfaceVariant
                                else MaterialTheme.colorScheme.surface,
                                RoundedCornerShape(14.dp)
                            )
                            .padding(12.dp)
                    ) {
                        Text(
                            m.text.ifBlank { if (sending && !mine) "…" else "" },
                            color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            style = if (m.kind == "tool") MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Start
                        )
                    }
                }
            }
        }
    }
}

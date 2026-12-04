package com.misaka.furina.ui.im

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import com.misaka.furina.ui.components.Furina
import com.misaka.furina.ui.components.FurinaAvatar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class ImMessage(val id: String, val sender: String, val body: String, val ts: Double)

/** 局域网 IM 单聊：轮询拉新消息（3 秒），发送后立即刷新。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImChatScreen(convId: String, rawTitle: String, onBack: () -> Unit) {
    val title = java.net.URLDecoder.decode(rawTitle, "UTF-8")
    val scope = rememberCoroutineScope()
    val messages = remember { mutableStateListOf<ImMessage>() }
    var myId by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    fun parse(arr: JSONArray): List<ImMessage> =
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ImMessage(o.optString("id"), o.optString("sender"), o.optString("body"), o.optDouble("ts", 0.0))
        }

    fun reload() {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { parse(Api.imMessages(convId)) } }
                .onSuccess { list ->
                    messages.clear()
                    messages.addAll(list)
                    error = ""
                }
                .onFailure { error = it.message ?: "加载失败" }
        }
    }

    LaunchedEffect(convId) {
        runCatching { withContext(Dispatchers.IO) { Api.imMe().optString("id") } }.onSuccess { myId = it }
        reload()
        while (true) {
            delay(3000)
            runCatching {
                withContext(Dispatchers.IO) { parse(Api.imMessages(convId)) }
            }.onSuccess { list ->
                if (list.size != messages.size || (list.isNotEmpty() && messages.isNotEmpty() && list.last().id != messages.last().id)) {
                    messages.clear()
                    messages.addAll(list)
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
        sending = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Api.imSend(convId, text) } }
                .onSuccess { input = ""; reload() }
                .onFailure { error = it.message ?: "发送失败" }
            sending = false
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
            Row(Modifier.fillMaxWidth().padding(12.dp).imePadding(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("发消息…") },
                    maxLines = 4
                )
                IconButton(onClick = { send() }, enabled = !sending && input.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
                }
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (error.isNotBlank()) {
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            if (messages.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages.size) { index ->
                        val m = messages[index]
                        val mine = m.sender == myId
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            if (!mine) {
                                FurinaAvatar(28.dp, Furina.happy)
                                androidx.compose.foundation.layout.Spacer(Modifier.padding(end = 6.dp))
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
                                    m.body,
                                    color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

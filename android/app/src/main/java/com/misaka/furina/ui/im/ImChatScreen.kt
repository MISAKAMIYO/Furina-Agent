package com.misaka.furina.ui.im

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.misaka.furina.data.Api
import com.misaka.furina.data.MobileEvents
import com.misaka.furina.ui.components.ChatBubble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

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
    val lifecycleOwner = LocalLifecycleOwner.current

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
        MobileEvents.start()
        reload()
        // 新消息走事件流即时刷新（并顺带把会话标记已读）；15 秒兜底轮询。
        // 只在页面处于前台时刷新，避免 App 在后台时把新消息误标已读。
        val listener: (JSONObject) -> Unit = { ev ->
            if (ev.optString("type") == "message.new" &&
                ev.optString("conversation_id") == convId &&
                lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) {
                reload()
            }
        }
        MobileEvents.addListener(listener)
        try {
            while (true) {
                delay(15000)
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) continue
                runCatching {
                    withContext(Dispatchers.IO) { parse(Api.imMessages(convId)) }
                }.onSuccess { list ->
                    if (list.size != messages.size || (list.isNotEmpty() && messages.isNotEmpty() && list.last().id != messages.last().id)) {
                        messages.clear()
                        messages.addAll(list)
                    }
                }
            }
        } finally {
            MobileEvents.removeListener(listener)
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
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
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
                            "发消息…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary
                    )
                )
                Spacer(Modifier.width(6.dp))
                FilledIconButton(
                    onClick = { send() },
                    enabled = !sending && input.isNotBlank(),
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
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(messages.size) { index ->
                        val m = messages[index]
                        val prev = messages.getOrNull(index - 1)
                        // 间隔超过 5 分钟才显示时间，避免每条都挂一行
                        val showTime = prev == null || m.ts - prev.ts > 300
                        Column {
                            if (showTime) {
                                Box(
                                    Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        imTimeLabel(m.ts),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            ChatBubble(m.body, mine = m.sender == myId)
                        }
                    }
                }
            }
        }
    }
}

/** 时间分隔：今天只显示时刻，昨天加「昨天」，跨年显示完整日期。 */
private fun imTimeLabel(tsSeconds: Double): String {
    if (tsSeconds <= 0.0) return ""
    val then = java.util.Calendar.getInstance().apply { timeInMillis = (tsSeconds * 1000).toLong() }
    val now = java.util.Calendar.getInstance()
    fun sameDay(a: java.util.Calendar, b: java.util.Calendar) =
        a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
            a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)

    val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
    val hm = fmt.format(then.time)
    if (sameDay(now, then)) return hm
    val yesterday = (now.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
    if (sameDay(yesterday, then)) return "昨天 $hm"
    fmt.applyPattern(if (then.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)) "M月d日 HH:mm" else "yyyy/M/d HH:mm")
    return fmt.format(then.time)
}

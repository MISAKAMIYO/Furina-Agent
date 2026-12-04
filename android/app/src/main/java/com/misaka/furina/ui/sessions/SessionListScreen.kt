package com.misaka.furina.ui.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class SessionItem(val id: String, val title: String, val preview: String, val updatedAt: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionListScreen(onOpenSession: (String, String) -> Unit, onUnpair: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<SessionItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }

    fun reload() {
        loading = true
        error = ""
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val arr = Api.sessions()
                    (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        SessionItem(
                            id = o.optString("id"),
                            title = o.optString("title", "新对话"),
                            preview = o.optString("preview", ""),
                            updatedAt = o.optString("updated_at", "")
                        )
                    }
                }
            }.onSuccess { items = it; loading = false }
                .onFailure { error = it.message ?: "加载失败"; loading = false }
        }
    }

    LaunchedEffect(Unit) { reload() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("会话") },
                actions = {
                    IconButton(onClick = { reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                    TextButton(onClick = onUnpair) { Text("断开") }
                }
            )
        }
    ) { pad ->
        when {
            loading -> Column(Modifier.fillMaxSize().padding(pad), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CircularProgressIndicator()
            }
            error.isNotBlank() -> Column(Modifier.fillMaxSize().padding(pad).padding(24.dp)) {
                Text(error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { reload() }) { Text("重试") }
            }
            items.isEmpty() -> Column(Modifier.fillMaxSize().padding(pad).padding(24.dp)) {
                Text("还没有会话。在电脑端发一条消息，或回聊天页新建。")
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(pad),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items) { s ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onOpenSession(s.id, s.title) }
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (s.preview.isNotBlank()) {
                                Text(
                                    s.preview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Text(s.updatedAt.take(16).replace("T", " "), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

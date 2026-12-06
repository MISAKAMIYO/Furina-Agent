package com.misaka.furina.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Context
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.misaka.furina.data.Api
import com.misaka.furina.data.AppContainer
import com.misaka.furina.service.EventService
import com.misaka.furina.ui.settings.BatteryGuideDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SessionItem(val id: String, val title: String, val preview: String, val updatedAt: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionListScreen(onOpenSession: (String, String) -> Unit, onUnpair: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var bgPush by remember { mutableStateOf(AppContainer.prefs.getBoolean("bg_push", true)) }
    var showBatteryGuide by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<SessionItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<SessionItem?>(null) }
    var creating by remember { mutableStateOf(false) }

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

    fun create() {
        if (creating) return
        creating = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Api.createSession("新的对话") } }
                .onSuccess { id -> onOpenSession(id, "新的对话") }
                .onFailure { error = it.message ?: "新建失败" }
            creating = false
            reload()
        }
    }

    fun delete(item: SessionItem) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Api.deleteSession(item.id) } }
                .onFailure { error = it.message ?: "删除失败" }
            pendingDelete = null
            reload()
        }
    }

    LaunchedEffect(Unit) { reload() }

    if (showBatteryGuide) {
        BatteryGuideDialog(onClose = { showBatteryGuide = false })
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除会话") },
            text = { Text("确定删除「${target.title}」？聊天记录会一起删掉。") },
            confirmButton = { TextButton(onClick = { delete(target) }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                TopAppBar(
                    title = {
                        Text(
                            "会话",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    actions = {
                        IconButton(onClick = { showBatteryGuide = true }) {
                            Icon(Icons.Default.BatteryAlert, contentDescription = "后台保活设置")
                        }
                        IconButton(onClick = {
                            bgPush = !bgPush
                            AppContainer.prefs.edit().putBoolean("bg_push", bgPush).apply()
                            if (bgPush) {
                                runCatching { EventService.Controller.start(ctx) }
                                Toast.makeText(ctx, "后台推送已开启", Toast.LENGTH_SHORT).show()
                            } else {
                                EventService.Controller.stop(ctx)
                                Toast.makeText(ctx, "后台推送已关闭", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(
                                if (bgPush) Icons.Default.Notifications else Icons.Default.NotificationsOff,
                                contentDescription = "后台推送"
                            )
                        }
                        IconButton(onClick = { create() }) {
                            Icon(Icons.Default.Add, contentDescription = "新建")
                        }
                        IconButton(onClick = { reload() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
                        }
                        TextButton(onClick = {
                            runCatching { EventService.Controller.stop(ctx) }
                            onUnpair()
                        }) { Text("断开") }
                    }
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                )
            }
        }
    ) { pad ->
        when {
            loading && items.isEmpty() -> Column(
                Modifier.fillMaxSize().padding(pad),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) { CircularProgressIndicator() }

            error.isNotBlank() && items.isEmpty() -> Column(Modifier.fillMaxSize().padding(pad).padding(24.dp)) {
                Text(error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { reload() }) { Text("重试") }
            }

            items.isEmpty() -> Column(Modifier.fillMaxSize().padding(pad).padding(24.dp)) {
                Text("还没有会话，点右上角 + 新建。")
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(pad),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items) { s ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onOpenSession(s.id, s.title) }
                            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                s.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (s.preview.isNotBlank()) {
                                Text(
                                    s.preview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            Text(
                                s.updatedAt.take(16).replace("T", " "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        IconButton(
                            onClick = { pendingDelete = s },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

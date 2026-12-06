package com.misaka.furina.ui.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private data class NoteEntry(val title: String, val body: String, val meta: String)

/** 记忆与知识库浏览：只读列表 + 搜索 + 详情弹窗。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            "记忆与知识库",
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
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            TabRow(
                selectedTabIndex = tab,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("记忆") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("知识库") })
            }
            when (tab) {
                0 -> NoteListTab(
                    hint = "搜索记忆内容…",
                    load = { keyword ->
                        val arr = if (keyword.isBlank()) Api.memoryList() else Api.memorySearch(keyword)
                        memoryEntries(arr)
                    }
                )

                else -> NoteListTab(
                    hint = "搜索知识条目…",
                    load = { keyword ->
                        val arr = if (keyword.isBlank()) Api.knowledgeList() else Api.knowledgeSearch(keyword)
                        knowledgeEntries(arr)
                    }
                )
            }
        }
    }
}

@Composable
private fun NoteListTab(hint: String, load: suspend (String) -> List<NoteEntry>) {
    var query by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<NoteEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<NoteEntry?>(null) }

    LaunchedEffect(query) {
        loading = true
        delay(300)
        runCatching { withContext(Dispatchers.IO) { load(query.trim()) } }
            .onSuccess {
                entries = it
                error = ""
            }
            .onFailure { error = it.message ?: "加载失败" }
        loading = false
    }

    detail?.let { entry ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(entry.title, style = MaterialTheme.typography.titleSmall) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(entry.body, style = MaterialTheme.typography.bodyMedium)
                    if (entry.meta.isNotBlank()) {
                        Text(
                            entry.meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("关闭") } }
        )
    }

    Column(Modifier.fillMaxSize()) {
        TextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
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

        when {
            loading && entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            entries.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    error.ifBlank { if (query.isBlank()) "这里还没有内容" else "没有匹配的结果" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            else -> LazyColumn(
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(entries) { entry ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { detail = entry }
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                entry.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (entry.meta.isNotBlank()) {
                                Text(
                                    entry.meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            entry.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun memoryEntries(arr: JSONArray): List<NoteEntry> = (0 until arr.length()).mapNotNull { i ->
    val o = arr.optJSONObject(i) ?: return@mapNotNull null
    val type = o.optString("memory_type", "记忆")
    val layer = when (o.optString("layer")) {
        "identity" -> "身份"
        "active" -> "常用"
        "surfaced" -> "浮现"
        "archive" -> "归档"
        else -> o.optString("layer")
    }
    val importance = o.optDouble("importance", 0.0)
    NoteEntry(
        title = listOf(type, layer).filter { it.isNotBlank() }.joinToString(" · "),
        body = o.optString("content"),
        meta = buildList {
            val time = o.optString("updated_at").take(16).replace("T", " ")
            if (time.isNotBlank()) add(time)
            if (importance > 0) add("重要度 ${"%.2f".format(importance)}")
        }.joinToString(" · ")
    )
}

private fun knowledgeEntries(arr: JSONArray): List<NoteEntry> = (0 until arr.length()).mapNotNull { i ->
    val o = arr.optJSONObject(i) ?: return@mapNotNull null
    val tags = o.optJSONArray("tags") ?: JSONArray()
    val tagText = (0 until tags.length()).mapNotNull { tags.optString(it).takeIf { t -> t.isNotBlank() } }
        .joinToString(" / ")
    val priority = o.optInt("priority", 0)
    NoteEntry(
        title = tagText.ifBlank { "知识条目" },
        body = o.optString("content"),
        meta = buildList {
            if (priority > 0) add("优先级 $priority")
            val time = o.optString("updated_at").take(16).replace("T", " ")
            if (time.isNotBlank()) add(time)
        }.joinToString(" · ")
    )
}

package com.misaka.furina.ui.computer

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class ProcInfo(val pid: Int, val name: String, val cpu: Double, val memory: Double, val status: String)

/** 电脑状态：系统信息、内存/磁盘占用、进程列表、一键截屏。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComputerScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<JSONObject?>(null) }
    var processes by remember { mutableStateOf<List<ProcInfo>>(emptyList()) }
    var shot by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    var shotLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch {
            loading = true
            runCatching {
                withContext(Dispatchers.IO) {
                    val infoObj = Api.computerInfo()
                    val procObj = Api.computerProcesses()
                    infoObj to procObj
                }
            }.onSuccess { (infoObj, procObj) ->
                info = infoObj.optJSONObject("result")
                val listArr = procObj.optJSONObject("result")?.optJSONArray("processes")
                processes = if (listArr == null) emptyList() else (0 until listArr.length()).mapNotNull { i ->
                    val o = listArr.optJSONObject(i) ?: return@mapNotNull null
                    ProcInfo(
                        pid = o.optInt("pid"),
                        name = o.optString("name", "?"),
                        cpu = o.optDouble("cpu", 0.0),
                        memory = o.optDouble("memory", 0.0),
                        status = o.optString("status", "")
                    )
                }
                error = ""
            }.onFailure { error = it.message ?: "读取失败" }
            loading = false
        }
    }

    fun capture() {
        if (shotLoading) return
        shotLoading = true
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { Api.computerScreenshot() }
            shot = bytes?.let {
                runCatching { BitmapFactory.decodeByteArray(it, 0, it.size).asImageBitmap() }.getOrNull()
            }
            if (shot == null) error = "截屏失败"
            shotLoading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            "电脑",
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
                        IconButton(onClick = { refresh() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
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
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                CardBox {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Computer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            info?.optString("hostname").orEmpty().ifBlank { "电脑状态" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (loading && info == null) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        val os = info?.optString("os").orEmpty()
                        val release = info?.optString("os_release").orEmpty()
                        if (os.isNotBlank()) {
                            Text(
                                trimLine("$os $release"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        val cpu = info?.optDouble("cpu_percent", -1.0) ?: -1.0
                        if (cpu >= 0) {
                            LabeledBar("CPU", cpu.toFloat() / 100f, "${"%.0f".format(cpu)}%")
                        }
                        val mem = info?.optJSONObject("memory")
                        if (mem != null) {
                            LabeledBar(
                                "内存",
                                (mem.optDouble("percent", 0.0) / 100.0).toFloat(),
                                "${"%.0f".format(mem.optDouble("percent", 0.0))}% · 共 ${formatBytes(mem.optDouble("total", 0.0))}"
                            )
                        }
                        val disk = info?.optJSONObject("disk")
                        if (disk != null) {
                            LabeledBar(
                                "磁盘",
                                (disk.optDouble("percent", 0.0) / 100.0).toFloat(),
                                "${"%.0f".format(disk.optDouble("percent", 0.0))}% · 剩余 ${formatBytes(disk.optDouble("free", 0.0))}"
                            )
                        }
                    }
                    if (error.isNotBlank()) {
                        Text(
                            error,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }

            item {
                CardBox {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "屏幕截图",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(onClick = { capture() }, enabled = !shotLoading) {
                            Text(if (shotLoading) "截取中…" else "截一张")
                        }
                    }
                    val image = shot
                    if (image != null) {
                        Image(
                            bitmap = image,
                            contentDescription = "电脑屏幕",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.FillWidth
                        )
                    } else {
                        Text(
                            "点右上角按钮截取电脑当前屏幕",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }

            item {
                Text(
                    "进程" + if (processes.isNotEmpty()) "（按 CPU 排序）" else "",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (processes.isEmpty() && !loading) {
                item {
                    Text(
                        "没有读到进程列表（电脑端可能没装 psutil）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(processes.size.coerceAtMost(40)) { index ->
                    val p = processes[index]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                p.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "PID ${p.pid} · ${p.status}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "CPU ${"%.1f".format(p.cpu)}% · 内存 ${"%.1f".format(p.memory)}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (processes.size > 40) {
                    item {
                        Text(
                            "只显示占用最高的 40 个进程",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CardBox(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(14.dp)
    ) {
        content()
    }
}

@Composable
private fun LabeledBar(label: String, fraction: Float, value: String) {
    Column(Modifier.padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.weight(1f))
            Text(
                value,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .padding(top = 4.dp)
        )
    }
}

private fun formatBytes(bytes: Double): String {
    if (bytes <= 0) return "0 B"
    val gb = bytes / 1024.0 / 1024.0 / 1024.0
    return if (gb >= 1) "${"%.1f".format(gb)} GB" else "${"%.0f".format(bytes / 1024.0 / 1024.0)} MB"
}

private fun trimLine(text: String): String = text.replace(Regex("\\s+"), " ").trim()

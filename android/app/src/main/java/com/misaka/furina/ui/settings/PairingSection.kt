package com.misaka.furina.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import com.misaka.furina.data.AppContainer
import com.misaka.furina.data.MobileEvents
import com.misaka.furina.service.EventService
import com.misaka.furina.ui.components.CartoonButton
import com.misaka.furina.ui.components.Furina
import com.misaka.furina.ui.pair.QrScannerDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 「连接电脑」区块：放在设置（我）里，不再作为启动页。
 * 地址与配对状态都持久化在手机本地；未连接时也能打开 App 看历史页面。
 */
@Composable
fun PairingSection(onPaired: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var host by remember {
        mutableStateOf(
            AppContainer.baseUrl.ifBlank {
                AppContainer.prefs.getString("last_host", "") ?: ""
            }
        )
    }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }

    if (scanning) {
        QrScannerDialog(
            onDismiss = { scanning = false },
            onResult = { raw ->
                scanning = false
                val parsed = runCatching { android.net.Uri.parse(raw) }.getOrNull()
                if (parsed != null && parsed.scheme == "furina") {
                    val h = parsed.getQueryParameter("host").orEmpty()
                    val p = parsed.getQueryParameter("port").orEmpty()
                    val c = parsed.getQueryParameter("code").orEmpty()
                    if (h.isNotBlank() && p.isNotBlank()) host = "http://$h:$p"
                    code = c
                    message = "已读取二维码，点「连接」完成配对"
                    ok = true
                } else {
                    code = raw.take(6)
                }
            }
        )
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("连接电脑", style = MaterialTheme.typography.titleMedium)
            Text(
                if (AppContainer.isPaired) "已连接：${AppContainer.baseUrl}" else "未连接",
                style = MaterialTheme.typography.bodySmall,
                color = if (AppContainer.isPaired) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = host,
                onValueChange = { host = it },
                label = { Text("电脑地址") },
                placeholder = { Text("http://192.168.1.23:58370 或 http://100.x.x.x:58370") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                CartoonButton("测试连接", {
                    val base = host.trim().trimEnd('/')
                    if (base.isBlank()) { message = "先填地址"; ok = false; return@CartoonButton }
                    AppContainer.prefs.edit().putString("last_host", base).apply()
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { Api.ping(base) }
                        message = if (r != null) "连得上：${r.optString("host")}（${r.optString("app")}）"
                        else "连不上，检查地址、电脑端是否启动、是否同一 Wi-Fi/Tailscale"
                        ok = r != null
                    }
                }, image = Furina.think, imageSize = 26.dp)

                CartoonButton("扫码", { scanning = true }, image = Furina.hydro, imageSize = 26.dp)
            }

            OutlinedTextField(
                value = code,
                onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6) },
                label = { Text("6 位配对码（电脑端生成）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            CartoonButton(
                text = if (busy) "连接中…" else "连接电脑",
                enabled = !busy && code.length == 6 && host.isNotBlank(),
                image = Furina.cheer,
                imageSize = 32.dp,
                onClick = {
                    busy = true
                    message = ""
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val base = host.trim().trimEnd('/')
                                AppContainer.prefs.edit().putString("last_host", base).apply()
                                AppContainer.setBaseUrl(base)
                                val deviceId = AppContainer.prefs.getString("device_id", null)
                                    ?: UUID.randomUUID().toString().also {
                                        AppContainer.prefs.edit().putString("device_id", it).apply()
                                    }
                                val res = Api.pair(code.trim(), deviceId, AppContainer.deviceName)
                                AppContainer.saveSession(base, res.getString("token"), AppContainer.deviceName)
                                runCatching { Api.imRegister(AppContainer.deviceName) }
                                runCatching { MobileEvents.start() }
                            }
                        }.onSuccess {
                            message = "配对成功"
                            ok = true
                            code = ""
                            onPaired()
                        }.onFailure {
                            message = it.message ?: "配对失败"
                            ok = false
                        }
                        busy = false
                    }
                }
            )

            if (message.isNotBlank()) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }

            if (AppContainer.isPaired) {
                TextButton(onClick = {
                    val base = host.trim().trimEnd('/')
                    if (base.isBlank()) { message = "先填地址"; ok = false; return@TextButton }
                    busy = true
                    scope.launch {
                        val good = withContext(Dispatchers.IO) { Api.verifyAt(base) }
                        if (good) {
                            AppContainer.moveTo(base)
                            runCatching { MobileEvents.start() }
                            message = "已换到新地址，配对保留"
                            ok = true
                            onPaired()
                        } else {
                            message = "这个地址不接受现有配对，检查地址或重新配对"
                            ok = false
                        }
                        busy = false
                    }
                }) { Text("用现有配对连接此地址") }

                TextButton(onClick = {
                    runCatching { EventService.Controller.stop(ctx) }
                    AppContainer.clearSession()
                    message = "已断开"
                    ok = true
                }) { Text("断开连接") }
            }
        }
    }
}

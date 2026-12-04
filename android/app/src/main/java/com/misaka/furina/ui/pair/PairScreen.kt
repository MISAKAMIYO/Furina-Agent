package com.misaka.furina.ui.pair

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import com.misaka.furina.data.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 配对页：填电脑地址（Tailscale IP:端口）+ 6 位配对码，或直接扫码。
 */
@Composable
fun PairScreen(onPaired: () -> Unit) {
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(AppContainer.baseUrl.ifBlank { "http://100.64.0.1:58370" }) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }

    if (scanning) {
        QrScannerDialog(
            onDismiss = { scanning = false },
            onResult = { raw ->
                scanning = false
                // 二维码格式：furina://pair?host=100.x.x.x&port=58370&code=123456
                val parsed = runCatching { android.net.Uri.parse(raw) }.getOrNull()
                if (parsed != null && parsed.scheme == "furina") {
                    val h = parsed.getQueryParameter("host").orEmpty()
                    val p = parsed.getQueryParameter("port").orEmpty()
                    val c = parsed.getQueryParameter("code").orEmpty()
                    if (h.isNotBlank() && p.isNotBlank()) host = "http://$h:$p"
                    code = c
                } else {
                    code = raw.take(6)
                }
            }
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("连接你的电脑", style = MaterialTheme.typography.headlineSmall)
        Text(
            "在电脑端打开「手机配对」生成 6 位码，或在手机与电脑都装好 Tailscale 后用 100.x 地址。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text("电脑地址") },
            placeholder = { Text("http://100.64.0.1:58370") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6) },
            label = { Text("6 位配对码") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )

        if (error.isNotBlank()) {
            Card {
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = !busy && code.length == 6 && host.isNotBlank(),
                onClick = {
                    busy = true
                    error = ""
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                AppContainer.setBaseUrl(host)
                                val deviceId = AppContainer.prefs.getString("device_id", null)
                                    ?: UUID.randomUUID().toString().also {
                                        AppContainer.prefs.edit().putString("device_id", it).apply()
                                    }
                                val res = Api.pair(code.trim(), deviceId, AppContainer.deviceName)
                                AppContainer.saveSession(host, res.getString("token"), AppContainer.deviceName)
                            }
                        }.onSuccess { onPaired() }
                            .onFailure { error = it.message ?: "配对失败" }
                        busy = false
                    }
                }
            ) { Text(if (busy) "配对中…" else "配对") }

            OutlinedButton(onClick = { scanning = true }) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                Spacer(Modifier.height(0.dp))
                Text(" 扫码")
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "提示：电脑端后端需监听 0.0.0.0 且手机能访问到；Tailscale 里用 `tailscale ip -4` 查看电脑地址。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

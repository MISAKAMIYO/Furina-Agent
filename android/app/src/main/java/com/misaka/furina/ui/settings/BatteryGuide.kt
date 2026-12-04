package com.misaka.furina.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * 厂商保活引导：一加/OPPO 是 ColorOS，重点跳自启动与耗电管理。
 * 每个入口都 try/catch：组件不存在就退回应用详情页，绝不 ANR。
 */
object BatteryHelper {
    fun isIgnoringBattery(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun requestIgnoreBattery(context: Context) {
        val uri = Uri.parse("package:${context.packageName}")
        val intents = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(uri),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        )
        openFirst(context, intents)
    }

    /** 各家「自启动 / 后台管理」页面。 */
    fun openAutoStart(context: Context) {
        val candidates = mutableListOf<Intent>()
        when (Build.MANUFACTURER.lowercase()) {
            "xiaomi", "redmi" -> candidates += Intent().setComponent(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
            )
            "huawei", "honor" -> candidates += Intent().setComponent(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
            )
            "oppo", "oneplus", "realme" -> {
                candidates += Intent().setComponent(
                    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
                )
                candidates += Intent().setComponent(
                    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity")
                )
                candidates += Intent().setComponent(
                    ComponentName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity")
                )
            }
            "vivo", "iqoo" -> candidates += Intent().setComponent(
                ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
            )
            "samsung" -> candidates += Intent().setComponent(
                ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")
            )
            "meizu" -> candidates += Intent().setComponent(
                ComponentName("com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity")
            )
        }
        candidates += Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        openFirst(context, candidates)
    }

    fun openAppDetails(context: Context) {
        openFirst(
            context,
            listOf(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        )
    }

    private fun openFirst(context: Context, intents: List<Intent>) {
        for (intent in intents) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Exception) {
                continue
            }
        }
    }
}

@Composable
fun BatteryGuideDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val ignoring = BatteryHelper.isIgnoringBattery(ctx)

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("后台保活设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "手机系统可能杀掉后台连接，导致收不到通知。按下面三步放行：",
                    style = MaterialTheme.typography.bodyMedium
                )
                StepRow("1", "允许自启动 / 后台运行") {
                    BatteryHelper.openAutoStart(ctx)
                }
                StepRow(
                    if (ignoring) "✓" else "2",
                    if (ignoring) "已忽略电池优化" else "忽略电池优化"
                ) {
                    BatteryHelper.requestIgnoreBattery(ctx)
                }
                StepRow("3", "在最近任务里锁定本应用（上滑卡片 → 锁定）") {
                    BatteryHelper.openAppDetails(ctx)
                }
                Text(
                    "一加/OPPO（ColorOS）：设置 → 电池 → 应用耗电管理 → 允许后台活动。",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("知道了") } }
    )
}

@Composable
private fun StepRow(mark: String, label: String, onClick: () -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(mark, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 8.dp))
        TextButton(onClick = onClick) { Text(label) }
    }
}

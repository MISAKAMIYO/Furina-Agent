package com.misaka.furina.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.misaka.furina.MainActivity
import com.misaka.furina.R

/** 通知渠道与展示：任务完成 / 异常 / 更新 / 审批 分开，方便用户单独静音。 */
object NotifyCenter {
    const val CH_SERVICE = "furina_service"
    const val CH_TASK = "furina_task"
    const val CH_APPROVAL = "furina_approval"
    const val CH_UPDATE = "furina_update"

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "后台连接", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Furina Agent 与电脑保持连接时的常驻通知"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_TASK, "任务结果", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "BetterGI / Agent 任务完成或失败"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_APPROVAL, "待审批", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "需要你批准的工具调用"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_UPDATE, "更新提醒", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    fun serviceNotification(ctx: Context): android.app.Notification {
        ensureChannels(ctx)
        return NotificationCompat.Builder(ctx, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Furina Agent")
            .setContentText("正在接收电脑端事件")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    fun show(ctx: Context, title: String, body: String, channel: String = CH_TASK, sessionId: String = "", imConvId: String = "") {
        ensureChannels(ctx)
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (sessionId.isNotBlank()) putExtra("open_session_id", sessionId)
            if (imConvId.isNotBlank()) putExtra("open_im_id", imConvId)
        }
        val pi = PendingIntent.getActivity(
            ctx, System.currentTimeMillis().toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        ctx.getSystemService(NotificationManager::class.java)
            .notify(System.currentTimeMillis().toInt(), n)
    }
}

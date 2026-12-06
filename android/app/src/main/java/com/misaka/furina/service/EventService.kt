package com.misaka.furina.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.misaka.furina.data.AppContainer
import com.misaka.furina.notify.NotifyCenter
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 前台服务：保持到电脑端 /api/mobile/events 的 WebSocket，收到事件就发本地通知。
 * 断线按 2s→4s→8s…→30s 退避重连。
 */
class EventService : Service() {
    companion object {
        const val ACTION_START = "com.misaka.furina.START_EVENTS"
        const val ACTION_STOP = "com.misaka.furina.STOP_EVENTS"
        private const val TAG = "EventService"
        private const val NOTIF_ID = 1001
    }

    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private var socket: WebSocket? = null
    private var attempt = 0
    private var stopped = false

    private val reconnect = Runnable { connect() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopped = true
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                // 系统重启服务时 intent 为 null：用户关了后台推送就别再常驻
                if (!AppContainer.prefs.getBoolean("bg_push", true)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                stopped = false
                startForegroundCompat()
                connect()
            }
        }
        return START_STICKY
    }

    /** Android 14+ 起前台服务必须声明类型；这里用 remoteMessaging，避开 dataSync 的 6 小时限额。 */
    private fun startForegroundCompat() {
        val notification = NotifyCenter.serviceNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun wsUrl(): String? {
        if (!AppContainer.isPaired) return null
        val base = AppContainer.baseUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        return "$base/api/mobile/events?token=${AppContainer.token}"
    }

    private fun connect() {
        if (stopped) return
        val url = wsUrl() ?: run { stopSelf(); return }
        handler.removeCallbacks(reconnect)
        socket?.close(1000, null)
        val req = Request.Builder().url(url).build()
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                attempt = 0
                Log.i(TAG, "events connected")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { handleEvent(JSONObject(text)) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "events failure: ${t.message}")
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!stopped) scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        if (stopped) return
        attempt = (attempt + 1).coerceAtMost(5)
        val delay = (2000L shl (attempt - 1)).coerceAtMost(30_000L)
        handler.postDelayed(reconnect, delay)
    }

    private fun handleEvent(obj: JSONObject) {
        when (val type = obj.optString("type")) {
            "hello", "pong" -> return
            "task.done" -> NotifyCenter.show(
                this,
                obj.optString("title", "任务完成"),
                obj.optString("body", ""),
                NotifyCenter.CH_TASK,
                obj.optString("session_id")
            )
            "task.error" -> NotifyCenter.show(
                this,
                obj.optString("title", "任务异常"),
                obj.optString("body", ""),
                NotifyCenter.CH_TASK
            )
            "approval.requested" -> NotifyCenter.show(
                this,
                obj.optString("title", "需要授权"),
                obj.optString("body", ""),
                NotifyCenter.CH_APPROVAL,
                obj.optString("session_id")
            )
            "update.available" -> NotifyCenter.show(
                this,
                obj.optString("title", "有可用更新"),
                obj.optString("body", ""),
                NotifyCenter.CH_UPDATE
            )
            "message.new" -> {
                val msg = obj.optJSONObject("message")
                val sender = msg?.optString("sender").orEmpty()
                if (sender.isNotBlank() && sender != AppContainer.prefs.getString("device_id", "")) {
                    NotifyCenter.show(
                        this,
                        obj.optString("title", "新消息"),
                        obj.optString("body", ""),
                        NotifyCenter.CH_TASK,
                        imConvId = obj.optString("conversation_id")
                    )
                }
            }
            "chat.done" -> NotifyCenter.show(
                this,
                obj.optString("title", "回复完成"),
                obj.optString("body", ""),
                NotifyCenter.CH_TASK,
                obj.optString("session_id")
            )
            else -> Log.d(TAG, "event: $type")
        }
    }

    override fun onDestroy() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        socket?.close(1000, "service stopped")
        socket = null
        super.onDestroy()
    }

    /** 便捷启停（供 UI 调用）。 */
    object Controller {
        fun start(ctx: Context) {
            val i = Intent(ctx, EventService::class.java).setAction(ACTION_START)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            val i = Intent(ctx, EventService::class.java).setAction(ACTION_STOP)
            ctx.startService(i)
        }
    }
}

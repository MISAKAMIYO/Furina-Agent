package com.misaka.furina.data

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.TimeUnit

/**
 * 手机端共享事件流：保持一条 /api/mobile/events 的 WebSocket，
 * 把 message.new 等事件分发给正在显示的页面（首页会话列表、IM 聊天页）。
 *
 * 断线按 2s→4s→…→30s 退避重连；事件回调统一切回主线程，
 * 方便调用方直接更新 Compose 状态。
 */
object MobileEvents {
    private val listeners = CopyOnWriteArraySet<(JSONObject) -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var socket: WebSocket? = null
    private var started = false
    private var attempt = 0
    private var connectedUrl = ""
    private val reconnect = Runnable { connect() }

    fun addListener(listener: (JSONObject) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (JSONObject) -> Unit) {
        listeners.remove(listener)
    }

    /** 已配对后调用；重复调用不会重建连接，地址变化时会切到新地址。 */
    fun start() {
        started = true
        val url = wsUrl()
        if (url != null && url != connectedUrl) {
            connect()
        } else if (socket == null) {
            connect()
        }
    }

    fun stop() {
        started = false
        attempt = 0
        connectedUrl = ""
        main.removeCallbacks(reconnect)
        socket?.close(1000, null)
        socket = null
    }

    private fun wsUrl(): String? {
        if (!AppContainer.isPaired) return null
        val base = AppContainer.baseUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        return "$base/api/mobile/events?token=${AppContainer.token}"
    }

    private fun connect() {
        if (!started) return
        val url = wsUrl() ?: return
        main.removeCallbacks(reconnect)
        val old = socket
        socket = null
        old?.close(1000, null)
        connectedUrl = url
        val req = Request.Builder().url(url).build()
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                attempt = 0
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val obj = runCatching { JSONObject(text) }.getOrNull() ?: return
                main.post {
                    for (listener in listeners) {
                        runCatching { listener(obj) }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket === socket) scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket === socket) scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        if (!started) return
        attempt = (attempt + 1).coerceAtMost(5)
        val delay = (2000L shl (attempt - 1)).coerceAtMost(30_000L)
        main.postDelayed(reconnect, delay)
    }
}

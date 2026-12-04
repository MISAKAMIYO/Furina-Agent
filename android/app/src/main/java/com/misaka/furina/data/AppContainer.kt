package com.misaka.furina.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 与电脑端 /api/mobile 接口通信的全部逻辑。
 *
 * 只用 OkHttp + org.json（无 Retrofit / 序列化插件），减少构建依赖。
 * token 存 EncryptedSharedPreferences，不写日志。
 */
object AppContainer {
    lateinit var prefs: SharedPreferences
        private set

    var baseUrl: String = ""
        private set
    var token: String = ""
        private set
    var deviceName: String = "一加 8T"
        private set

    fun init(context: Context) {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        prefs = EncryptedSharedPreferences.create(
            context,
            "furina_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        baseUrl = prefs.getString("base_url", "") ?: ""
        token = prefs.getString("token", "") ?: ""
        deviceName = prefs.getString("device_name", "一加 8T") ?: "一加 8T"
    }

    /** 配对前先设置地址（baseUrl 的 setter 对外只读）。 */
    fun setBaseUrl(base: String) {
        baseUrl = base.trim().trimEnd('/')
    }

    fun saveSession(base: String, tok: String, name: String) {
        baseUrl = base.trimEnd('/')
        token = tok
        deviceName = name
        prefs.edit()
            .putString("base_url", baseUrl)
            .putString("token", tok)
            .putString("device_name", name)
            .apply()
    }

    fun clearSession() {
        baseUrl = ""
        token = ""
        prefs.edit().remove("base_url").remove("token").apply()
    }

    val isPaired: Boolean get() = baseUrl.isNotBlank() && token.isNotBlank()
}

object Api {
    private const val JSON = "application/json; charset=utf-8"

    @Volatile
    private var currentCall: okhttp3.Call? = null

    /** 打断当前 SSE（用于「立即发送」）。 */
    fun cancelCurrent() {
        currentCall?.cancel()
        currentCall = null
    }

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // SSE 长连接不超时
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun authed(url: String): Request.Builder =
        Request.Builder().url(url).header("Authorization", "Bearer ${AppContainer.token}")

    /** 配对：拿一次性配对码换 token。 */
    fun pair(code: String, deviceId: String, deviceName: String): JSONObject {
        val body = JSONObject()
            .put("code", code.trim())
            .put("device_id", deviceId)
            .put("device_name", deviceName)
            .toString()
            .toRequestBody(JSON.toMediaType())
        val req = Request.Builder()
            .url("${AppContainer.baseUrl}/api/mobile/pair")
            .post(body)
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("配对失败（HTTP ${resp.code}）：$text")
            return JSONObject(text)
        }
    }

    fun sessions(): JSONArray {
        val req = authed("${AppContainer.baseUrl}/api/mobile/sessions").get().build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 401) error("登录已失效，请重新配对")
            if (!resp.isSuccessful) error("加载会话失败（HTTP ${resp.code}）")
            return JSONObject(text).optJSONArray("items") ?: JSONArray()
        }
    }

    /** 新建会话，返回 id。 */
    fun createSession(title: String = ""): String {
        val body = JSONObject().put("title", title).toString().toRequestBody(JSON.toMediaType())
        val req = authed("${AppContainer.baseUrl}/api/mobile/sessions").post(body).build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("新建会话失败（HTTP ${resp.code}）")
            return JSONObject(text).getJSONObject("session").optString("id")
        }
    }

    fun deleteSession(sessionId: String) {
        val req = authed("${AppContainer.baseUrl}/api/mobile/sessions/$sessionId").delete().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("删除失败（HTTP ${resp.code}）")
        }
    }

    /** 批准/拒绝挂起的工具调用。 */
    fun decideApproval(approvalId: String, allow: Boolean) {
        val body = JSONObject().put("decision", if (allow) "allow" else "deny")
            .toString().toRequestBody(JSON.toMediaType())
        val req = authed("${AppContainer.baseUrl}/api/mobile/approvals/$approvalId").post(body).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("审批提交失败（HTTP ${resp.code}）")
        }
    }

    fun messages(sessionId: String): JSONArray {
        val req = authed("${AppContainer.baseUrl}/api/mobile/sessions/$sessionId/messages").get().build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("加载消息失败（HTTP ${resp.code}）")
            return JSONObject(text).optJSONArray("items") ?: JSONArray()
        }
    }

    /** 发消息并逐条回调 SSE 事件；调用方负责在后台线程执行。 */
    fun sendStream(sessionId: String, text: String, onEvent: (String, JSONObject) -> Unit) {
        val body = JSONObject().put("session_id", sessionId).put("text", text)
            .toString().toRequestBody(JSON.toMediaType())
        val req = authed("${AppContainer.baseUrl}/api/mobile/chat/send").post(body).build()
        val call = http.newCall(req)
        currentCall = call
        try {
        call.execute().use { resp ->
            if (!resp.isSuccessful) error("发送失败（HTTP ${resp.code}）")
            val source = resp.body?.source() ?: error("空响应")
            var event = "message"
            val data = StringBuilder()
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                when {
                    line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                    line.startsWith("data:") -> data.append(line.removePrefix("data:").trim())
                    line.isEmpty() -> {
                        if (data.isNotEmpty()) {
                            runCatching { onEvent(event, JSONObject(data.toString())) }
                            data.setLength(0)
                            event = "message"
                        }
                    }
                }
            }
        }
        } finally {
            currentCall = null
        }
    }

    // ── 局域网 IM ──────────────────────────────────────────────

    private fun imGet(path: String): JSONObject {
        val req = authed("${AppContainer.baseUrl}$path").get().build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("请求失败（HTTP ${resp.code}）")
            return JSONObject(text)
        }
    }

    private fun imPost(path: String, payload: JSONObject): JSONObject {
        val body = payload.toString().toRequestBody(JSON.toMediaType())
        val req = authed("${AppContainer.baseUrl}$path").post(body).build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("请求失败（HTTP ${resp.code}）")
            return JSONObject(text)
        }
    }

    fun imRegister(nickname: String): JSONObject = imPost("/api/mobile/im/register", JSONObject().put("nickname", nickname))

    fun imMe(): JSONObject = imGet("/api/mobile/im/me").getJSONObject("user")

    fun imUsers(): JSONArray = imGet("/api/mobile/im/users").optJSONArray("items") ?: JSONArray()

    fun imConversations(): JSONArray = imGet("/api/mobile/im/conversations").optJSONArray("items") ?: JSONArray()

    fun imCreateConversation(peer: String): JSONObject =
        imPost("/api/mobile/im/conversations", JSONObject().put("peer", peer)).getJSONObject("conversation")

    fun imMessages(convId: String, before: Double = 0.0): JSONArray =
        imGet("/api/mobile/im/conversations/$convId/messages?limit=100" + if (before > 0) "&before=$before" else "")
            .optJSONArray("items") ?: JSONArray()

    fun imSend(convId: String, body: String): JSONObject =
        imPost("/api/mobile/im/conversations/$convId/messages", JSONObject().put("body", body))

    /** 探活：填地址时确认能连上。 */
    fun ping(base: String): JSONObject? {
        val req = Request.Builder().url("${base.trimEnd('/')}/api/mobile/ping").get().build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else JSONObject(resp.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    /** 打断服务端生成（「立即发送」前调用）。 */
    fun interrupt(sessionId: String) {
        val body = JSONObject().put("session_id", sessionId).toString().toRequestBody(JSON.toMediaType())
        val req = authed("${AppContainer.baseUrl}/api/mobile/chat/interrupt").post(body).build()
        runCatching { http.newCall(req).execute().close() }
    }
}

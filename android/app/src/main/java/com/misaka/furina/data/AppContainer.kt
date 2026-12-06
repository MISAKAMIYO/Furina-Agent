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
        prefs = openPrefs(context)
        baseUrl = prefs.getString("base_url", "") ?: ""
        token = prefs.getString("token", "") ?: ""
        deviceName = prefs.getString("device_name", "一加 8T") ?: "一加 8T"
    }

    /**
     * 打开本地存储：优先加密存储，失败时回退普通存储。
     *
     * 有些 ROM 的 Keystore 在重启/升级后会取不到主密钥，加密存储这时会抛异常；
     * 以前没有兜底，一旦读不出来就等同于「未配对」，只能重新扫码。
     */
    private fun openPrefs(context: Context): SharedPreferences {
        val plain = context.getSharedPreferences("furina_secure_plain", Context.MODE_PRIVATE)
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val enc = EncryptedSharedPreferences.create(
                context,
                "furina_secure",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            // 真读一次：坏密钥/坏文件会在这里抛异常，而不是悄悄返回空值
            val encBase = enc.getString("base_url", null)
            if (encBase.isNullOrBlank() && !plain.getString("base_url", null).isNullOrBlank()) {
                // 之前降级用过普通存储：继续用它，别让配对信息在两种存储间来回丢
                plain
            } else {
                enc
            }
        } catch (t: Throwable) {
            android.util.Log.w("AppContainer", "加密存储不可用，回退普通存储", t)
            plain
        }
    }

    /** 续签成功后覆盖本地 token（其余字段不动）。 */
    fun updateToken(tok: String) {
        token = tok
        prefs.edit().putString("token", tok).apply()
    }

    /** 配对前先设置地址（baseUrl 的 setter 对外只读）。 */
    fun setBaseUrl(base: String) {
        baseUrl = base.trim().trimEnd('/')
    }

    /** 换电脑地址但保留配对（token 与 device_id 不变）。 */
    fun moveTo(base: String) {
        setBaseUrl(base)
        prefs.edit().putString("base_url", baseUrl).putString("last_host", baseUrl).apply()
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
        MobileEvents.stop()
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

    /**
     * 执行一次普通请求：401（token 过期）时静默续签并重试一次。
     * 续签也失败才会把 401 交给调用方，提示重新配对。
     */
    private fun exec(make: () -> Request.Builder): okhttp3.Response {
        val first = http.newCall(make().build()).execute()
        if (first.code != 401) return first
        first.close()
        refreshToken()
        return http.newCall(make().build()).execute()
    }

    /** 用现有 token 换一张新的长期 token；成功则覆盖本地。 */
    fun refreshToken(): Boolean {
        if (!AppContainer.isPaired) return false
        val body = "{}".toRequestBody(JSON.toMediaType())
        val req = authed("${AppContainer.baseUrl}/api/mobile/token/refresh").post(body).build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val tok = JSONObject(resp.body?.string().orEmpty()).optString("token")
                if (tok.isBlank()) return@use false
                AppContainer.updateToken(tok)
                true
            }
        }.getOrDefault(false)
    }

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
        exec { authed("${AppContainer.baseUrl}/api/mobile/sessions").get() }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 401) error("登录已失效，请重新配对")
            if (!resp.isSuccessful) error("加载会话失败（HTTP ${resp.code}）")
            return JSONObject(text).optJSONArray("items") ?: JSONArray()
        }
    }

    /** 新建会话，返回 id。 */
    fun createSession(title: String = ""): String {
        val body = JSONObject().put("title", title).toString().toRequestBody(JSON.toMediaType())
        exec { authed("${AppContainer.baseUrl}/api/mobile/sessions").post(body) }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("新建会话失败（HTTP ${resp.code}）")
            return JSONObject(text).getJSONObject("session").optString("id")
        }
    }

    fun deleteSession(sessionId: String) {
        exec { authed("${AppContainer.baseUrl}/api/mobile/sessions/$sessionId").delete() }.use { resp ->
            if (!resp.isSuccessful) error("删除失败（HTTP ${resp.code}）")
        }
    }

    /** 批准/拒绝挂起的工具调用。 */
    fun decideApproval(approvalId: String, allow: Boolean) {
        val body = JSONObject().put("decision", if (allow) "allow" else "deny")
            .toString().toRequestBody(JSON.toMediaType())
        exec { authed("${AppContainer.baseUrl}/api/mobile/approvals/$approvalId").post(body) }.use { resp ->
            if (!resp.isSuccessful) error("审批提交失败（HTTP ${resp.code}）")
        }
    }

    /** 仍挂起的审批：重进聊天页 / 点审批通知时恢复审批卡。 */
    fun pendingApprovals(sessionId: String): JSONArray {
        val sid = java.net.URLEncoder.encode(sessionId, "UTF-8")
        exec { authed("${AppContainer.baseUrl}/api/mobile/approvals?session_id=$sid").get() }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("加载待审批失败（HTTP ${resp.code}）")
            return JSONObject(text).optJSONArray("items") ?: JSONArray()
        }
    }

    fun messages(sessionId: String): JSONArray {
        exec { authed("${AppContainer.baseUrl}/api/mobile/sessions/$sessionId/messages").get() }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("加载消息失败（HTTP ${resp.code}）")
            return JSONObject(text).optJSONArray("items") ?: JSONArray()
        }
    }

    /** 解析一条 SSE 流并逐条回调；阻塞到流结束。 */
    private fun streamCall(call: okhttp3.Call, failPrefix: String, onEvent: (String, JSONObject) -> Unit) {
        currentCall = call
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val text = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                    error("$failPrefix（HTTP ${resp.code}）$text")
                }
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

    /** 发消息并逐条回调 SSE 事件；调用方负责在后台线程执行。 */
    fun sendStream(sessionId: String, text: String, onEvent: (String, JSONObject) -> Unit) {
        val body = JSONObject().put("session_id", sessionId).put("text", text)
            .toString().toRequestBody(JSON.toMediaType())
        val req = authed("${AppContainer.baseUrl}/api/mobile/chat/send").post(body).build()
        streamCall(http.newCall(req), "发送失败", onEvent)
    }

    /** 续传：接上仍在进行的生成，seq > after 的事件由服务端补发。 */
    fun chatStream(sessionId: String, after: Int, onEvent: (String, JSONObject) -> Unit) {
        val sid = java.net.URLEncoder.encode(sessionId, "UTF-8")
        val req = authed("${AppContainer.baseUrl}/api/mobile/chat/stream?session_id=$sid&after=$after").get().build()
        streamCall(http.newCall(req), "续传失败", onEvent)
    }

    /** 会话当前是否有进行中的生成（重进聊天页时用它决定要不要续传）。 */
    fun runState(sessionId: String): JSONObject {
        val sid = java.net.URLEncoder.encode(sessionId, "UTF-8")
        exec { authed("${AppContainer.baseUrl}/api/mobile/chat/run?session_id=$sid").get() }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("查询生成状态失败（HTTP ${resp.code}）")
            return JSONObject(text)
        }
    }

    /** 用现有 token 校验某个地址是否就是这台电脑；换 IP/端口时免重新配对。 */
    fun verifyAt(base: String): Boolean {
        if (AppContainer.token.isBlank()) return false
        val url = base.trim().trimEnd('/') + "/api/mobile/chat/run?session_id="
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${AppContainer.token}")
            .get()
            .build()
        return runCatching { http.newCall(req).execute().use { it.isSuccessful } }.getOrDefault(false)
    }

    // ── 局域网 IM ──────────────────────────────────────────────

    private fun imGet(path: String): JSONObject {
        exec { authed("${AppContainer.baseUrl}$path").get() }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("请求失败（HTTP ${resp.code}）")
            return JSONObject(text)
        }
    }

    private fun imPost(path: String, payload: JSONObject): JSONObject {
        val body = payload.toString().toRequestBody(JSON.toMediaType())
        exec { authed("${AppContainer.baseUrl}$path").post(body) }.use { resp ->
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

    // ── 音乐播放器遥控 ────────────────────────────────────────

    /** 读取电脑端音乐页上报的播放状态（标题/歌手/进度/歌词行等）。 */
    fun musicState(): JSONObject {
        exec { authed("${AppContainer.baseUrl}/api/mobile/music/state").get() }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("读取播放状态失败（HTTP ${resp.code}）")
            return JSONObject(text)
        }
    }

    /** 下发播放控制：toggle / next / prev / seek / volume / mode / fav。 */
    fun musicCommand(action: String, value: Double = 0.0) {
        val body = JSONObject().put("action", action).put("value", value)
            .toString().toRequestBody(JSON.toMediaType())
        exec { authed("${AppContainer.baseUrl}/api/mobile/music/command").post(body) }.use { resp ->
            if (!resp.isSuccessful) error("控制失败（HTTP ${resp.code}）")
        }
    }

    /** 封面字节：路径是电脑端的 /api/music/cover/xxx，手机走带 token 的代理接口。 */
    fun musicCover(path: String): ByteArray? {
        if (path.isBlank()) return null
        val name = java.net.URLEncoder.encode(path.substringAfterLast('/'), "UTF-8")
        return runCatching {
            exec { authed("${AppContainer.baseUrl}/api/mobile/music/cover?path=$name").get() }.use { resp ->
                if (resp.isSuccessful) resp.body?.bytes() else null
            }
        }.getOrNull()
    }

    /** 电脑端曲库（手机本地播放用）。 */
    fun musicPlaylist(): JSONArray =
        imGet("/api/mobile/music/playlist").optJSONArray("items") ?: JSONArray()

    /**
     * 音频流地址：播放器加 Authorization 头不方便，
     * 后端 /api/mobile/music/stream 用 ?token= 校验，支持 Range 拖动。
     */
    fun musicStreamUri(filename: String): String {
        val name = java.net.URLEncoder.encode(filename, "UTF-8")
        val token = java.net.URLEncoder.encode(AppContainer.token, "UTF-8")
        return "${AppContainer.baseUrl}/api/mobile/music/stream?filename=$name&token=$token"
    }

    // ── 五子棋 ────────────────────────────────────────────────

    fun gomokuNew(): JSONObject = imPost("/api/mobile/gomoku/new", JSONObject())

    fun gomokuMove(gameId: String, row: Int, col: Int): JSONObject =
        imPost("/api/mobile/gomoku/move", JSONObject().put("game_id", gameId).put("row", row).put("col", col))

    // ── 记忆 / 知识库 ─────────────────────────────────────────

    fun memoryList(): JSONArray = imGet("/api/mobile/memory/list").optJSONArray("data") ?: JSONArray()

    fun memorySearch(keyword: String): JSONArray =
        imPost("/api/mobile/memory/search", JSONObject().put("query", keyword)).optJSONArray("data") ?: JSONArray()

    fun knowledgeList(): JSONArray = imGet("/api/mobile/knowledge/list").optJSONArray("data") ?: JSONArray()

    fun knowledgeSearch(keyword: String): JSONArray =
        imPost("/api/mobile/knowledge/search", JSONObject().put("query", keyword)).optJSONArray("data") ?: JSONArray()

    // ── 聊天记录搜索 ──────────────────────────────────────────

    fun searchMessages(keyword: String, sessionId: String = ""): JSONArray {
        val q = java.net.URLEncoder.encode(keyword, "UTF-8")
        val sid = java.net.URLEncoder.encode(sessionId, "UTF-8")
        return imGet("/api/mobile/chat/search?q=$q&session_id=$sid").optJSONArray("items") ?: JSONArray()
    }

    // ── 电脑状态与截屏 ────────────────────────────────────────

    fun computerInfo(): JSONObject = imGet("/api/mobile/computer/info")

    fun computerProcesses(): JSONObject = imGet("/api/mobile/computer/processes")

    fun computerScreenshot(): ByteArray? = runCatching {
        exec { authed("${AppContainer.baseUrl}/api/mobile/computer/screenshot").get() }.use { resp ->
            if (resp.isSuccessful) resp.body?.bytes() else null
        }
    }.getOrNull()

    /** 下载任意外链图片（生图结果等），不带设备 token。 */
    fun fetchImage(url: String): ByteArray? = runCatching {
        http.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.bytes() else null
        }
    }.getOrNull()

    // ── 好感度 ────────────────────────────────────────────────

    fun likabilityStatus(): JSONObject = imGet("/api/mobile/likability/status")

    fun likabilityInteract(type: String): JSONObject =
        imPost("/api/mobile/likability/interact", JSONObject().put("type", type))

    // ── 图片生成 & 翻译 ───────────────────────────────────────

    fun imageGenerate(prompt: String): JSONObject =
        imPost("/api/mobile/imagegen/generate", JSONObject().put("prompt", prompt))

    fun translate(text: String, from: String, to: String): JSONObject =
        imPost(
            "/api/mobile/translate",
            JSONObject().put("text", text).put("source_lang", from).put("target_lang", to)
        )
}

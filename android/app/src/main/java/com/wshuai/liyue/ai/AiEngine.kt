package com.wshuai.liyue.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.wshuai.liyue.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Any OpenAI-compatible service works; both values can be changed in the settings. */
internal const val DEFAULT_AI_BASE_URL = "https://openrouter.ai/api/v1"

/** Free, good at Chinese, and answers without a thinking phase, so it fits the 30 s limit. */
internal const val DEFAULT_AI_MODEL = "google/gemma-4-31b-it:free"

private const val MAX_RESPONSE_BYTES = 2_000_000L

/** A failed AI request; [message] is short Chinese text that can be shown as is. */
internal class AiException(message: String) : Exception(message)

/** Same scheme as the Keenable key: AES-GCM with a key that never leaves the Android Keystore. */
private class AiVault(ctx: Context) {
    private val name = "liyue.ai.v1"
    private val prefs = ctx.getSharedPreferences("ai_auth", Context.MODE_PRIVATE)
    fun configured() = prefs.contains("data")
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(create: Boolean): SecretKey {
        (store().getKey(name, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun save(value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val data = cipher.iv + cipher.doFinal(value.toByteArray())
        check(prefs.edit().putString("data", Base64.encodeToString(data, Base64.NO_WRAP)).commit())
    }
    fun delete() {
        // Forget the ciphertext first, so a keystore error cannot leave the key looking saved.
        check(prefs.edit().clear().commit())
        store().deleteEntry(name)
    }
    fun load(): String {
        val data = Base64.decode(requireNotNull(prefs.getString("data", null)), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, data, 0, 12))
        return String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8)
    }
}

/** Settings and the one HTTP call behind every AI feature. */
internal object AiEngine {
    private val http by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(30, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }

    private fun settings(ctx: Context) = ctx.getSharedPreferences("ai_settings", Context.MODE_PRIVATE)

    fun configured(ctx: Context): Boolean = AiVault(ctx).configured()
    fun baseUrl(ctx: Context): String = settings(ctx).getString("base_url", null) ?: DEFAULT_AI_BASE_URL
    fun model(ctx: Context): String = settings(ctx).getString("model", null) ?: DEFAULT_AI_MODEL

    /** Saves the endpoint, and the key when [key] is not blank. Returns an error to show, or null when saved. */
    suspend fun save(ctx: Context, key: String, baseUrl: String, model: String): String? {
        val secret = key.trim()
        val base = normalizeBaseUrl(baseUrl) ?: return "服务地址无效，需要以 https:// 开头"
        val modelId = model.trim()
        if (modelId.length !in 1..200 || modelId.any { it.isWhitespace() }) return "模型名无效"
        if (secret.isNotEmpty() && !validKey(secret)) return "请粘贴完整 Key，不含引号或网址"
        // A saved key belongs to one service and must not be sent to another by accident.
        if (secret.isEmpty() && configured(ctx) && hostOf(base) != hostOf(baseUrl(ctx)))
            return "更换服务地址时，请同时粘贴该服务的 Key"
        return withContext(Dispatchers.IO) {
            try {
                val old = settings(ctx)
                if (secret.isNotEmpty() && configured(ctx) && hostOf(base) != hostOf(baseUrl(ctx))) AiVault(ctx).delete()
                check(old.edit().putString("base_url", base).putString("model", modelId).commit())
                if (secret.isNotEmpty()) AiVault(ctx).save(secret)
                null
            } catch (e: Exception) {
                "无法访问设备密钥库，请解锁重试"
            }
        }
    }

    /** Returns an error to show, or null when deleted. */
    suspend fun deleteKey(ctx: Context): String? = withContext(Dispatchers.IO) {
        try {
            AiVault(ctx).delete()
            null
        } catch (e: Exception) {
            if (configured(ctx)) "删除失败，请重试" else null
        }
    }

    /** Makes a tiny request with the saved settings. Returns success and the text to show. */
    suspend fun test(): Pair<Boolean, String> = try {
        chat("这是连接测试。只回复 JSON：{\"ok\":true}", "")
        true to "连接正常"
    } catch (e: AiException) {
        false to e.message.orEmpty()
    }

    /**
     * Sends one prompt and returns the model's text. Throws only [AiException] (or cancellation).
     * Instructions and data share one user message because some free models refuse a system role.
     */
    suspend fun chat(instructions: String, data: String): String {
        val ctx = App.instance
        if (!configured(ctx)) throw AiException("还没有设置 AI Key")
        val secret = withContext(Dispatchers.IO) {
            try { AiVault(ctx).load() } catch (e: Exception) { null }
        } ?: throw AiException("无法读取已保存的 Key，请重新粘贴")
        val base = normalizeBaseUrl(baseUrl(ctx)) ?: throw AiException("服务地址无效")
        val prompt = if (data.isEmpty()) instructions else "$instructions\n\n数据：\n$data"
        val body = JSONObject().put("model", model(ctx))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            .put("temperature", 0.2).put("max_tokens", 4000).put("stream", false)
        val request = Request.Builder().url("$base/chat/completions")
            .header("Authorization", "Bearer $secret")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return send(http.newCall(request))
    }

    private suspend fun send(call: Call): String = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                cont.resumeWithException(networkError(e))
            }

            override fun onResponse(call: Call, response: Response) {
                val text = try {
                    response.use { read(it) }
                } catch (e: AiException) {
                    cont.resumeWithException(e); return
                } catch (e: IOException) {
                    cont.resumeWithException(networkError(e)); return
                } catch (e: Exception) {
                    cont.resumeWithException(AiException("AI 返回的内容无法读取")); return
                }
                cont.resume(text)
            }
        })
    }

    private fun read(response: Response): String {
        if (!response.isSuccessful) throw AiException(httpMessage(response.code))
        val source = response.body?.source() ?: throw AiException("AI 没有返回内容")
        if (source.request(MAX_RESPONSE_BYTES + 1)) throw AiException("AI 返回的内容过大")
        return completionText(source.readUtf8())
    }

    private fun networkError(e: IOException) =
        AiException(if (e is InterruptedIOException) "AI 响应超时，请稍后重试" else "连接 AI 服务失败，请检查网络")
}

private fun hostOf(url: String): String? = url.toHttpUrlOrNull()?.let { "${it.host}:${it.port}" }

internal fun validKey(key: String): Boolean =
    key.length in 8..512 && key.all { it.code in 33..126 } && "://" !in key && '"' !in key && '\'' !in key

/** An HTTPS base address without a trailing slash or the endpoint path, or null when unusable. */
internal fun normalizeBaseUrl(raw: String): String? {
    val url = raw.trim().trimEnd('/').removeSuffix("/chat/completions").toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null)
        return null
    return url.toString().trimEnd('/')
}

internal fun httpMessage(code: Int): String = when (code) {
    400, 422 -> "AI 服务不接受这个请求，请检查模型名"
    401 -> "Key 无效，请在设置里更换"
    402 -> "账号额度不足"
    403 -> "这个 Key 没有使用该模型的权限"
    404 -> "模型不可用，请检查模型名和账号的隐私设置"
    408, 504 -> "AI 响应超时，请稍后重试"
    429 -> "请求过于频繁或当日免费次数已用完，请稍后再试"
    in 300..399 -> "服务地址发生跳转，请检查地址"
    in 500..599 -> "AI 服务暂时不可用，请稍后重试"
    else -> "AI 请求失败" + if (code > 0) " · $code" else ""
}

/** The assistant's text in a chat completion. A 200 response can still carry an error. */
internal fun completionText(raw: String): String {
    val json = try { JSONObject(raw) } catch (e: Exception) { throw AiException("AI 返回的内容无法读取") }
    val choice = json.optJSONArray("choices")?.optJSONObject(0)
    (json.optJSONObject("error") ?: choice?.optJSONObject("error"))?.let { throw AiException(httpMessage(it.optInt("code"))) }
    val text = when (val content = choice?.optJSONObject("message")?.opt("content")) {
        is String -> content
        is JSONArray -> (0 until content.length()).joinToString("") {
            content.optJSONObject(it)?.opt("text") as? String ?: ""
        }
        else -> ""
    }
    if (text.isBlank()) throw AiException(
        if (choice?.optString("finish_reason") == "length") "模型没有写完回答，请换一个模型" else "AI 没有返回内容")
    return text
}

private val thinking = Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL)

/** Every outermost JSON object or array in a model's answer, ignoring code fences and prose around it. */
internal fun jsonCandidates(answer: String): List<Any> {
    val text = answer.take(200_000).replace(thinking, " ")
    val found = mutableListOf<Any>()
    var at = 0
    var tries = 0
    while (tries++ < 50) {
        at = text.indexOfAny(charArrayOf('{', '['), at)
        if (at < 0) break
        val end = closingIndex(text, at)
        val value: Any? = if (end < 0) null else try {
            val part = text.substring(at, end + 1)
            if (part[0] == '{') JSONObject(part) else JSONArray(part)
        } catch (e: Exception) { null }
        if (value == null) at++ else { found += value; at = end + 1 }
    }
    return found
}

/** Index of the bracket that closes the one at [start], or -1. Brackets inside strings do not count. */
private fun closingIndex(text: String, start: Int): Int {
    var depth = 0
    var quoted = false
    var i = start
    while (i < text.length) {
        val c = text[i]
        if (quoted) {
            if (c == '\\') i++ else if (c == '"') quoted = false
        } else when (c) {
            '"' -> quoted = true
            '{', '[' -> depth++
            '}', ']' -> if (--depth == 0) return i
        }
        i++
    }
    return -1
}

/** The first object in [answer] that has one of [keys]. */
internal fun answerObject(answer: String, vararg keys: String): JSONObject? =
    jsonCandidates(answer).filterIsInstance<JSONObject>().firstOrNull { o -> keys.any { o.has(it) } }

/** The array under [key], or a bare array when the model left out the wrapping object. */
internal fun answerArray(answer: String, key: String): JSONArray? {
    val all = jsonCandidates(answer)
    return all.firstNotNullOfOrNull { (it as? JSONObject)?.optJSONArray(key) }
        ?: all.firstNotNullOfOrNull { it as? JSONArray }
}

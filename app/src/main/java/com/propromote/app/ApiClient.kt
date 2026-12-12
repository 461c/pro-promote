package com.propromote.app

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

internal data class Profile(
    val name: String = "默认", val base: String = "https://api.openai.com/v1",
    val key: String = "", val model: String = "", val extra: String = "{}",
    val system: String = "", val stream: Boolean = true, val format: String = "自动"
) {
    fun url(models: Boolean = false): HttpUrl {
        val u = base.trim().toHttpUrlOrNull()
        require(u != null && u.isHttps && u.username.isEmpty() && u.password.isEmpty() &&
            u.query == null && u.fragment == null) { "请填写有效的 HTTPS 基础地址，不含账号、查询参数或锚点" }
        val path = u.encodedPath.trimEnd('/').removeSuffix("/chat/completions")
        return u.newBuilder().encodedPath(path + if (models) "/models" else "/chat/completions").build()
    }

    fun extraFields(): JSONObject {
        val fields = try { JSONObject(extra.ifBlank { "{}" }) }
        catch (_: Exception) { throw IllegalArgumentException("附加字段须为 JSON 对象") }
        require(listOf("model", "messages", "stream").none { fields.has(it) }) {
            "附加字段不能覆盖 model、messages 或 stream"
        }
        return fields
    }

    fun validate(requireModel: Boolean = true) {
        url()
        require(key.isNotBlank() && key.trim().all { it.code in 33..126 }) { "请填写有效密钥" }
        require(!requireModel || model.isNotBlank()) { "请填写模型名称" }
        extraFields()
    }
}

internal class HttpFailure(val status: Int, val rejected: String) :
    IOException("HTTP $status · " + when (status) {
        400, 422 -> "请检查模型及请求参数"
        401 -> "请检查 API 密钥"
        402 -> "请检查账户余额或计费状态"
        403 -> "请检查模型访问权限"
        404 -> "请检查接口地址或模型名称"
        429 -> "请求过于频繁或额度不足，请稍后重试"
        in 500..599 -> "服务暂不可用，请稍后重试"
        else -> "请求失败，请检查服务配置"
    })

internal fun networkMessage(e: Throwable): String = when (e) {
    is HttpFailure, is IllegalArgumentException -> e.message ?: "请求失败"
    is SocketTimeoutException -> "请求超时，输入已保留"
    is IOException -> "连接中断，请检查网络和服务地址"
    else -> "接口返回异常，请检查模型和服务配置"
}

internal data class Reply(val text: String, val tokens: Int?, val truncated: Boolean = false)

internal class ApiClient(private val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(30, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS)
    .callTimeout(5, TimeUnit.MINUTES).followRedirects(false).followSslRedirects(false)
    .retryOnConnectionFailure(false).build()) {

    private fun request(p: Profile, models: Boolean) = Request.Builder().url(p.url(models))
        .header("Authorization", "Bearer ${p.key.trim()}")

    private suspend fun <T> execute(request: Request, read: (Response) -> T): T =
        suspendCancellableCoroutine { cont ->
            val call = http.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            if (!it.isSuccessful) throw HttpFailure(it.code, it.peekBody(4096).string().lowercase())
                            read(it)
                        }
                        if (cont.isActive) cont.resume(result)
                    } catch (e: Exception) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            })
        }

    suspend fun models(p: Profile): List<String> {
        p.validate(false)
        return execute(request(p, true).get().build()) {
            val data = JSONObject(it.body!!.string()).getJSONArray("data")
            List(data.length()) { i -> data.getJSONObject(i).getString("id") }.distinct().sorted()
        }
    }

    suspend fun send(p: Profile, body: JSONObject, onDelta: (String) -> Unit): Reply {
        val req = request(p, false).post(body.toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        return execute(req) { r ->
            val data = r.body!!.source()
            val stream = r.header("Content-Type").orEmpty().contains("event-stream", true) ||
                data.rangeEquals(0, okio.ByteString.of(100, 97, 116, 97, 58))
            if (!stream) {
                val obj = JSONObject(data.readUtf8())
                val choice = obj.getJSONArray("choices").getJSONObject(0)
                val content = choice.getJSONObject("message").opt("content") as? String
                Reply(content.orEmpty(), usage(obj), choice.optString("finish_reason") == "length")
            } else {
                val sb = StringBuilder()
                var tokens: Int? = null
                var finish = ""
                var done = false
                while (true) {
                    val line = data.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val event = line.substring(5).trim()
                    if (event == "[DONE]") { done = true; break }
                    if (event.isBlank()) continue
                    val obj = JSONObject(event)
                    if (obj.has("error")) throw IOException("stream error")
                    tokens = usage(obj) ?: tokens
                    val choice = obj.optJSONArray("choices")?.optJSONObject(0) ?: continue
                    (choice.opt("finish_reason") as? String)?.let { finish = it }
                    val delta = choice.optJSONObject("delta")?.opt("content") as? String ?: continue
                    sb.append(delta)
                    onDelta(delta)
                }
                Reply(sb.toString(), tokens, finish == "length" || (!done && finish.isEmpty()))
            }
        }
    }

    private fun usage(obj: JSONObject) = obj.optJSONObject("usage")?.optInt("total_tokens", -1)?.takeIf { it >= 0 }
}

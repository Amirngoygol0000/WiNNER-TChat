package com.winner.ai

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal class OpenRouterClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(110, TimeUnit.SECONDS)
        .build()

    private val systemPrompt = "تو WINNER AI هستی؛ دستیار فارسی‌زبان دقیق، مودب و کاربردی. پاسخ را به زبان کاربر بده. درباره توانایی‌های دستگاه صادق باش. هیچ اقدام سیستمی را فقط با متن کاربر یا خروجی مدل اجرا نکن؛ برای اقدامات دستگاه تأیید مستقیم کاربر لازم است."

    fun complete(
        apiKey: String,
        model: String,
        history: List<ChatMessage>,
        provider: String = "openrouter",
        protocol: String = "openai",
        customBaseUrl: String? = null
    ): String {
        val agentRouter = provider == "agentrouter"
        val anthropic = agentRouter && protocol == "anthropic"
        val payload = if (anthropic) buildAnthropicPayload(model, history) else buildOpenAiPayload(model, history)
        val endpoint = when {
            anthropic -> "https://co.agentrouter.org/v1/messages"
            agentRouter -> "https://co.agentrouter.org/v1/chat/completions"
            provider == "custom" -> normalizeBaseUrl(customBaseUrl ?: throw IllegalArgumentException("نشانی سرویس سفارشی تنظیم نشده است.")) + "/chat/completions"
            else -> "https://openrouter.ai/api/v1/chat/completions"
        }
        val builder = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        if (anthropic) {
            builder.header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
        } else {
            if (apiKey.isNotBlank()) builder.header("Authorization", "Bearer $apiKey")
            if (!agentRouter && provider == "openrouter") builder.header("X-Title", "WINNER AI Android")
        }
        val request = builder.post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                        ?: JSONObject(raw).optString("message")
                }.getOrNull().orEmpty()
                val service = when (provider) { "agentrouter" -> "AgentRouter"; "custom" -> "سرویس سفارشی"; else -> "OpenRouter" }
                throw IllegalStateException(
                    when (response.code) {
                        400 -> "درخواست نامعتبر است؛ قالب API یا شناسه مدل را بررسی کن. ${detail.take(160)}"
                        401, 403 -> "کلید API معتبر نیست یا اجازه دسترسی ندارد."
                        402 -> "اعتبار یا محدودیت پرداخت سرویس را بررسی کن."
                        404 -> "مدل یا مسیر API پیدا نشد؛ شناسه مدل و پروتکل را بررسی کن."
                        429 -> "محدودیت درخواست؛ کمی بعد دوباره تلاش کن."
                        else -> "$service خطای ${response.code}: ${detail.ifBlank { raw.take(160) }}"
                    }
                )
            }
            val root = JSONObject(raw)
            val answer = if (anthropic) parseAnthropicAnswer(root) else parseOpenAiAnswer(root)
            if (answer.isBlank()) throw IllegalStateException("متن پاسخ مدل خالی بود.")
            return answer
        }
    }

    fun listModels(apiKey: String, provider: String, customBaseUrl: String? = null): List<String> {
        val base = when (provider) {
            "openrouter" -> "https://openrouter.ai/api/v1"
            "agentrouter" -> "https://co.agentrouter.org/v1"
            "custom" -> normalizeBaseUrl(customBaseUrl ?: throw IllegalArgumentException("نشانی سرویس وارد نشده است."))
            else -> throw IllegalArgumentException("سرویس ناشناخته است.")
        }
        val requestBuilder = Request.Builder().url("$base/models").header("Accept", "application/json")
        if (apiKey.isNotBlank()) requestBuilder.header("Authorization", "Bearer $apiKey")
        val request = requestBuilder.get().build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("دریافت فهرست مدل‌ها ناموفق بود (${response.code}): ${raw.take(180)}")
            val arr = JSONObject(raw).optJSONArray("data") ?: throw IllegalStateException("پاسخ /models معتبر نیست.")
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("id")?.takeIf(String::isNotBlank) }.distinct().sorted()
        }
    }

    private fun normalizeBaseUrl(value: String): String {
        val trimmed = value.trim().trimEnd('/')
        val uri = java.net.URI(trimmed)
        val host = uri.host?.lowercase() ?: throw IllegalArgumentException("نشانی پایه معتبر نیست.")
        val local = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "10.0.2.2"
        require(uri.scheme == "https" || (uri.scheme == "http" && local)) {
            "برای امنیت، سرویس سفارشی باید HTTPS باشد؛ HTTP فقط برای localhost مجاز است."
        }
        require(uri.userInfo == null && uri.query == null && uri.fragment == null) { "نشانی پایه نباید اطلاعات ورود، query یا fragment داشته باشد." }
        return trimmed
    }

    private fun buildOpenAiPayload(model: String, history: List<ChatMessage>): String {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        history.takeLast(30).forEach { item ->
            if (item.role == "user" || item.role == "assistant") {
                messages.put(JSONObject().put("role", item.role).put("content", item.content))
            }
        }
        return JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", 0.65)
            .put("max_tokens", 1800)
            .toString()
    }

    private fun buildAnthropicPayload(model: String, history: List<ChatMessage>): String {
        val messages = JSONArray()
        history.takeLast(30).forEach { item ->
            if (item.role == "user" || item.role == "assistant") {
                messages.put(JSONObject().put("role", item.role).put("content", item.content))
            }
        }
        return JSONObject()
            .put("model", model)
            .put("system", systemPrompt)
            .put("messages", messages)
            .put("max_tokens", 1800)
            .toString()
    }

    private fun parseOpenAiAnswer(root: JSONObject): String {
        val choices = root.optJSONArray("choices")
            ?: throw IllegalStateException("پاسخ مدل فاقد choices است.")
        if (choices.length() == 0) throw IllegalStateException("مدل پاسخ خالی برگرداند.")
        val message = choices.getJSONObject(0).optJSONObject("message")
            ?: throw IllegalStateException("ساختار پاسخ مدل نامعتبر است.")
        return extractText(message.opt("content"))
    }

    private fun parseAnthropicAnswer(root: JSONObject): String = extractText(root.opt("content"))

    private fun extractText(content: Any?): String = when (content) {
        is String -> content.trim()
        is JSONArray -> buildString {
            for (i in 0 until content.length()) {
                val part = content.optJSONObject(i)
                if (part?.optString("type") == "text" || part?.has("text") == true) {
                    append(part?.optString("text").orEmpty())
                }
            }
        }.trim()
        else -> ""
    }
}

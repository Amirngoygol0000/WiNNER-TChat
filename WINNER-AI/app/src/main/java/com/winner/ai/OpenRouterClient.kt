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
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(75, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()

    fun complete(apiKey: String, model: String, history: List<ChatMessage>): String {
        val messages = JSONArray()
        messages.put(
            JSONObject()
                .put("role", "system")
                .put("content", "تو WINNER AI هستی؛ دستیار فارسی‌زبان دقیق، مودب و کاربردی. پاسخ را به زبان کاربر بده. دربارهٔ توانایی‌های دستگاه صادق باش. هیچ اقدام سیستمی را فقط با متن کاربر یا خروجی مدل اجرا نکن؛ برای اقدامات دستگاه تأیید مستقیم کاربر لازم است.")
        )
        history.takeLast(30).forEach { item ->
            if (item.role == "user" || item.role == "assistant") {
                messages.put(JSONObject().put("role", item.role).put("content", item.content))
            }
        }

        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", 0.65)
            .put("max_tokens", 1800)
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val request = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .header("X-Title", "WINNER AI Android")
            .post(payload)
            .build()

        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                throw IllegalStateException(
                    when (response.code) {
                        401, 403 -> "کلید API معتبر نیست یا اجازهٔ دسترسی ندارد."
                        402 -> "اعتبار یا محدودیت پرداخت OpenRouter را بررسی کن."
                        404 -> "مدل انتخاب‌شده پیدا نشد؛ شناسهٔ مدل را بررسی کن."
                        429 -> "محدودیت درخواست؛ کمی بعد دوباره تلاش کن."
                        else -> "خطای سرور ${response.code}: ${detail.ifBlank { raw.take(180) }}"
                    }
                )
            }
            val root = JSONObject(raw)
            val choices = root.optJSONArray("choices")
                ?: throw IllegalStateException("پاسخ مدل فاقد choices است.")
            if (choices.length() == 0) throw IllegalStateException("مدل پاسخ خالی برگرداند.")
            val message = choices.getJSONObject(0).optJSONObject("message")
                ?: throw IllegalStateException("ساختار پاسخ مدل نامعتبر است.")
            val content = message.opt("content")
            val answer = when (content) {
                is String -> content
                is JSONArray -> buildString {
                    for (i in 0 until content.length()) {
                        val part = content.optJSONObject(i)
                        append(part?.optString("text").orEmpty())
                    }
                }
                else -> ""
            }.trim()
            if (answer.isBlank()) throw IllegalStateException("متن پاسخ مدل خالی بود.")
            return answer
        }
    }
}

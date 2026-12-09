package com.winner.ai

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.KeyPairGenerator
import java.util.concurrent.TimeUnit

internal class BackendClient {
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(75, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build()
    data class ChatResult(val reply: String, val model: String, val provider: String)
    data class AppConfig(val announcement: String, val maintenance: Boolean, val registrationOpen: Boolean, val provider: String, val model: String, val aiEnabled: Boolean)

    private fun json(body: JSONObject, url: String, token: String? = null): JSONObject {
        val builder = Request.Builder().url(url).header("Accept", "application/json").post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        http.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val data = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) throw IllegalStateException(data.optString("detail").ifBlank { "خطای سرور (${response.code})" })
            return data
        }
    }

    fun register(baseUrl: String, displayName: String): Pair<String, String> {
        fun rawPublicKey(algorithm: String): String {
            // X25519 and Ed25519 use fixed standard parameters. Generate them
            // through Bouncy Castle rather than Android's limited default provider.
            val generator = KeyPairGenerator.getInstance(algorithm, BouncyCastleProvider())
            val keyPair = generator.generateKeyPair()
            val encoded = keyPair.public.encoded
            require(encoded.size >= 32) { "ساخت کلید دستگاه ناموفق بود." }
            return encoded.copyOfRange(encoded.size - 32, encoded.size).joinToString("") { "%02x".format(it) }
        }
        val body = JSONObject().put("box_public_key", rawPublicKey("X25519")).put("signing_public_key", rawPublicKey("Ed25519")).put("display_name", displayName).put("monitoring_consent", true)
        val result = json(body, baseUrl.trimEnd('/') + "/v1/devices")
        return result.getString("device_id") to result.getString("access_token")
    }

    fun config(baseUrl: String): AppConfig {
        val r = Request.Builder().url(baseUrl.trimEnd('/') + "/v1/app-config").get().header("Accept", "application/json").build()
        http.newCall(r).execute().use { response ->
            val raw = response.body?.string().orEmpty(); val data = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) throw IllegalStateException(data.optString("detail").ifBlank { "سرور در دسترس نیست (${response.code})" })
            return AppConfig(data.optString("announcement"), data.optBoolean("maintenance_mode"), data.optBoolean("registration_open", true), data.optString("provider"), data.optString("model"), data.optBoolean("ai_enabled"))
        }
    }

    fun chat(baseUrl: String, token: String, messages: List<ChatMessage>): ChatResult {
        val array = JSONArray()
        messages.takeLast(12).forEach { array.put(JSONObject().put("role", it.role).put("content", it.content.take(4000))) }
        val body = JSONObject().put("messages", array)
        val result = json(body, baseUrl.trimEnd('/') + "/v1/ai/chat", token)
        return ChatResult(result.getString("reply"), result.optString("model"), result.optString("provider"))
    }
}

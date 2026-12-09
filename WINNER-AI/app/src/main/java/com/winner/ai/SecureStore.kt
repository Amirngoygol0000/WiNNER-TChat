package com.winner.ai

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

internal object SecureStore {
    private const val ALIAS = "winner_ai_v2_aes_key"
    private const val PREFS = "winner_ai_secure_v2"
    private const val IV_SIZE = 12

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val payload = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val payload = Base64.decode(value, Base64.NO_WRAP)
        require(payload.size > IV_SIZE) { "دادهٔ رمزنگاری‌شده نامعتبر است." }
        val iv = payload.copyOfRange(0, IV_SIZE)
        val ciphertext = payload.copyOfRange(IV_SIZE, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun saveApiKey(context: Context, key: String) {
        prefs(context).edit().putString("api_key", encrypt(key)).apply()
    }

    fun loadApiKey(context: Context): String? =
        prefs(context).getString("api_key", null)?.let { runCatching { decrypt(it) }.getOrNull() }

    fun clearApiKey(context: Context) {
        prefs(context).edit().remove("api_key").apply()
    }

    fun saveModel(context: Context, model: String) {
        prefs(context).edit().putString("model", model).apply()
    }

    fun loadModel(context: Context): String =
        prefs(context).getString("model", "openrouter/auto") ?: "openrouter/auto"

    fun saveHistory(context: Context, messages: List<ChatMessage>) {
        val array = JSONArray()
        messages.takeLast(80).forEach {
            array.put(JSONObject().put("role", it.role).put("content", it.content).put("time", it.time))
        }
        prefs(context).edit().putString("history", encrypt(array.toString())).apply()
    }

    fun loadHistory(context: Context): MutableList<ChatMessage> {
        val encoded = prefs(context).getString("history", null) ?: return mutableListOf()
        return runCatching {
            val array = JSONArray(decrypt(encoded))
            MutableList(array.length()) { i ->
                val item = array.getJSONObject(i)
                ChatMessage(
                    role = item.getString("role"),
                    content = item.getString("content"),
                    time = item.optLong("time")
                )
            }
        }.getOrElse { mutableListOf() }
    }

    fun clearHistory(context: Context) {
        prefs(context).edit().remove("history").apply()
    }
}

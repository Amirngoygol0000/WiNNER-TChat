package com.winner.ai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.Locale
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private val worker = Executors.newSingleThreadExecutor()
    private val http = OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(75)).build()
    private val history = mutableListOf<Pair<String, String>>()
    private lateinit var transcript: TextView
    private lateinit var messageInput: EditText
    private lateinit var keyInput: EditText
    private lateinit var modelInput: EditText
    private lateinit var status: TextView
    private var tts: TextToSpeech? = null
    private var speech: SpeechRecognizer? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildUi()
        keyInput.setText(KeyVault.read(this).orEmpty())
        status.text = "آماده‌ام؛ کلید OpenRouter را وارد و ذخیره کن."
        requestAudioPermission()
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 14)
            setBackgroundColor(Color.rgb(9, 9, 13))
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 12)
        }
        content.addView(label("WINNER AI", 27, Color.rgb(255, 51, 79), true))
        content.addView(label("دستیار فارسی هوشمند • نسخه آزمایشی ۰.۱", 14, Color.LTGRAY))
        keyInput = EditText(this).apply {
            hint = "کلید OpenRouter (فقط روی همین گوشی ذخیره می‌شود)"
            setSingleLine(true)
            inputType = 129
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.rgb(28, 28, 36))
            setPadding(14, 8, 14, 8)
        }
        content.addView(keyInput, lp())
        modelInput = EditText(this).apply {
            setSingleLine(true)
            setText("openrouter/auto")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "شناسه مدل"
            setBackgroundColor(Color.rgb(28, 28, 36))
            setPadding(14, 8, 14, 8)
        }
        content.addView(modelInput, lp())
        content.addView(actionButton("ذخیره امن کلید API") {
            val value = keyInput.text.toString().trim()
            if (value.isBlank()) status.text = "ابتدا کلید را وارد کن."
            else {
                runCatching { KeyVault.write(this, value) }
                    .onSuccess { status.text = "کلید به‌صورت رمزنگاری‌شده روی دستگاه ذخیره شد." }
                    .onFailure { status.text = "ذخیره امن ناموفق بود: ${it.message}" }
            }
        }, lp())
        status = label("در حال آماده‌سازی…", 13, Color.LTGRAY)
        content.addView(status, lp())
        transcript = label("گفت‌وگو اینجا نمایش داده می‌شود.", 16, Color.WHITE)
        transcript.setPadding(14, 14, 14, 14)
        transcript.setBackgroundColor(Color.rgb(20, 20, 28))
        content.addView(transcript, lp())
        messageInput = EditText(this).apply {
            hint = "پیامت را بنویس…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.rgb(28, 28, 36))
            setPadding(14, 10, 14, 10)
            minLines = 2
            gravity = Gravity.TOP
        }
        content.addView(messageInput, lp())
        content.addView(actionButton("ارسال پیام") { sendMessage() }, lp())
        content.addView(actionButton("🎙 گفتار به متن فارسی") { startSpeech() }, lp())
        content.addView(actionButton("پاک کردن گفت‌وگو") {
            history.clear()
            transcript.text = "گفت‌وگو پاک شد."
        }, lp())
        content.addView(label("فعلاً کنترل گوشی و اجرای فرمان‌های روت فعال نیست. این قابلیت فقط پس از طراحی فهرست مجاز و تأیید جداگانه برای هر عمل حساس اضافه می‌شود.", 12, Color.LTGRAY))
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(page)
    }

    private fun label(text: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            gravity = Gravity.RIGHT
        }

    private fun lp() = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = 10
    }

    private fun actionButton(text: String, click: () -> Unit) = Button(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(Color.rgb(190, 25, 52))
            cornerRadius = 18f
        }
        setOnClickListener { click() }
    }

    private fun sendMessage() {
        val prompt = messageInput.text.toString().trim()
        val key = KeyVault.read(this) ?: keyInput.text.toString().trim()
        val model = modelInput.text.toString().trim().ifBlank { "openrouter/auto" }
        if (prompt.isBlank()) return
        if (key.isBlank()) {
            status.text = "ابتدا کلید OpenRouter را وارد و ذخیره کن."
            return
        }
        history.add("user" to prompt)
        append("شما", prompt)
        messageInput.setText("")
        status.text = "در حال دریافت پاسخ…"
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(messageInput.windowToken, 0)

        worker.execute {
            try {
                val messages = JSONArray()
                messages.put(JSONObject().put("role", "system").put(
                    "content",
                    "تو WINNER AI هستی؛ یک دستیار فارسی‌زبان دقیق، امن و کاربردی. پاسخ‌ها را ترجیحاً فارسی و روشن بده. هیچ فرمانی را روی دستگاه اجرا نمی‌کنی."
                ))
                history.takeLast(20).forEach { (role, text) ->
                    messages.put(JSONObject().put("role", role).put("content", text))
                }
                val body = JSONObject()
                    .put("model", model)
                    .put("messages", messages)
                    .put("temperature", 0.6)
                    .toString()
                    .toRequestBody("application/json; charset=utf-8".toMediaType())
                val request = Request.Builder()
                    .url("https://openrouter.ai/api/v1/chat/completions")
                    .header("Authorization", "Bearer $key")
                    .header("Content-Type", "application/json")
                    .post(body)
                    .build()
                http.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}: ${raw.take(300)}")
                    val answer = JSONObject(raw).getJSONArray("choices")
                        .getJSONObject(0).getJSONObject("message").getString("content")
                    history.add("assistant" to answer)
                    runOnUiThread {
                        append("WINNER AI", answer)
                        status.text = "پاسخ دریافت شد."
                        if (ttsReady) tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "winner-reply")
                    }
                }
            } catch (e: Exception) {
                history.removeLastOrNull()
                runOnUiThread { status.text = "خطا: ${e.message ?: "ارتباط برقرار نشد"}" }
            }
        }
    }

    private fun append(who: String, text: String) {
        transcript.append("\n\n$who:\n$text")
    }

    private fun requestAudioPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 41)
        }
    }

    private fun startSpeech() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "سرویس تشخیص گفتار روی دستگاه در دسترس نیست."
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            requestAudioPermission()
            return
        }
        speech?.destroy()
        speech = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { status.text = "گوش می‌دهم…" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { status.text = "در حال تبدیل گفتار…" }
                override fun onError(error: Int) { status.text = "تشخیص گفتار ناموفق بود (کد $error)." }
                override fun onResults(results: Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!spoken.isNullOrBlank()) messageInput.setText(spoken)
                    status.text = "متن گفتار آماده است؛ برای ارسال دکمه ارسال را بزن."
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        speech?.startListening(intent)
    }

    override fun onInit(statusCode: Int) {
        ttsReady = statusCode == TextToSpeech.SUCCESS
        if (ttsReady) {
            val result = tts?.setLanguage(Locale("fa", "IR"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                ttsReady = false
            }
        }
    }

    override fun onDestroy() {
        speech?.destroy()
        tts?.stop()
        tts?.shutdown()
        worker.shutdownNow()
        super.onDestroy()
    }
}

private object KeyVault {
    private const val ALIAS = "winner_ai_openrouter_key_v1"
    private const val PREFS = "winner_ai_secure"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun write(context: Context, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        val encoded = Base64.encodeToString(packed, Base64.NO_WRAP)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("api_key", encoded).apply()
    }

    fun read(context: Context): String? {
        val packedText = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("api_key", null) ?: return null
        return runCatching {
            val packed = Base64.decode(packedText, Base64.NO_WRAP)
            require(packed.size > 12)
            val iv = packed.copyOfRange(0, 12)
            val ciphertext = packed.copyOfRange(12, packed.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }
}

package com.winner.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private val worker = Executors.newSingleThreadExecutor()
    private val client = OpenRouterClient()
    private val history = mutableListOf<ChatMessage>()
    private lateinit var transcript: TextView
    private lateinit var messageInput: EditText
    private lateinit var status: TextView
    private lateinit var sendButton: Button
    private var tts: TextToSpeech? = null
    private var speech: SpeechRecognizer? = null
    private var ttsReady = false
    private var speakReplies = true
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        history.addAll(SecureStore.loadHistory(this))
        tts = TextToSpeech(this, this)
        buildUi()
        renderHistory()
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 14, 16, 12)
            setBackgroundColor(Color.rgb(9, 9, 13))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = TextView(this).apply {
            text = "WINNER AI"
            textSize = 25f
            setTextColor(Color.rgb(255, 55, 82))
            setTypeface(typeface, Typeface.BOLD)
        }
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(smallButton("تنظیمات") { showSettings() })
        page.addView(header)
        page.addView(label("دستیار فارسی • نسخه ۰.۲.۰", 12, Color.LTGRAY))

        status = label("آماده‌ام.", 12, Color.rgb(190, 190, 200))
        status.setPadding(0, 8, 0, 8)
        page.addView(status)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.rgb(18, 18, 25))
        }
        transcript = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(14, 14, 14, 14)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            gravity = Gravity.RIGHT
            setTextIsSelectable(true)
        }
        scroll.addView(transcript)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        messageInput = EditText(this).apply {
            hint = "پیامت را بنویس…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(13, 10, 13, 10)
            minLines = 2
            maxLines = 5
            gravity = Gravity.TOP or Gravity.RIGHT
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = rounded(Color.rgb(30, 30, 40), 16)
        }
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        inputRow.addView(messageInput, LinearLayout.LayoutParams(0, -2, 1f))
        inputRow.addView(smallButton("🎙") { startSpeech() })
        page.addView(inputRow)
        sendButton = actionButton("ارسال") { sendMessage() }
        page.addView(sendButton)
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        quickRow.addView(smallButton("گفت‌وگوی جدید") { confirmClearHistory() })
        quickRow.addView(smallButton("میان‌بر گوشی") { showDeviceShortcuts() })
        quickRow.addView(smallButton("خواندن آخرین پاسخ") { speakLastAnswer() })
        page.addView(quickRow)
        setContentView(page)
    }

    private fun label(text: String, size: Int, color: Int) = TextView(this).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(color)
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        gravity = Gravity.RIGHT
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    private fun smallButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 12f
        setOnClickListener { action() }
    }

    private fun actionButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        background = rounded(Color.rgb(190, 25, 52), 18f)
        setOnClickListener { action() }
    }

    private fun renderHistory() {
        if (history.isEmpty()) {
            transcript.text = "سلام! من WINNER AI هستم.\nکلید OpenRouter را از تنظیمات وارد کن و گفت‌وگو را شروع کن."
            return
        }
        transcript.text = history.joinToString("\n\n") { item ->
            val who = if (item.role == "user") "شما" else "WINNER AI"
            "$who:\n${item.content}"
        }
    }

    private fun appendMessage(message: ChatMessage) {
        history.add(message)
        if (history.size > 80) history.removeAt(0)
        SecureStore.saveHistory(this, history)
        renderHistory()
    }

    private fun sendMessage() {
        if (busy) return
        val prompt = messageInput.text.toString().trim()
        if (prompt.isBlank()) return
        val key = SecureStore.loadApiKey(this)
        if (key.isNullOrBlank()) {
            status.text = "ابتدا کلید OpenRouter را از تنظیمات ذخیره کن."
            showSettings()
            return
        }
        val model = SecureStore.loadModel(this)
        appendMessage(ChatMessage("user", prompt))
        messageInput.setText("")
        hideKeyboard()
        setBusy(true)
        status.text = "در حال دریافت پاسخ از $model …"
        val snapshot = history.toList()
        worker.execute {
            try {
                val answer = client.complete(key, model, snapshot)
                runOnUiThread {
                    appendMessage(ChatMessage("assistant", answer))
                    status.text = "پاسخ دریافت شد."
                    setBusy(false)
                    if (speakReplies && ttsReady) speak(answer)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = e.message ?: "ارتباط برقرار نشد."
                    setBusy(false)
                }
            }
        }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        sendButton.isEnabled = !value
        sendButton.text = if (value) "در حال پاسخ…" else "ارسال"
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(messageInput.windowToken, 0)
    }

    private fun showSettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 4)
        }
        val keyField = EditText(this).apply {
            hint = "کلید OpenRouter"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setText(SecureStore.loadApiKey(this@MainActivity).orEmpty())
        }
        val modelField = EditText(this).apply {
            hint = "شناسه مدل؛ نمونه: openrouter/auto"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setText(SecureStore.loadModel(this@MainActivity))
        }
        val showKey = CheckBox(this).apply {
            text = "نمایش کلید API"
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, checked ->
                keyField.inputType = InputType.TYPE_CLASS_TEXT or
                    if (checked) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    else InputType.TYPE_TEXT_VARIATION_PASSWORD
                keyField.setSelection(keyField.text.length)
            }
        }
        val autoSpeak = CheckBox(this).apply {
            text = "خواندن خودکار پاسخ‌ها"
            setTextColor(Color.WHITE)
            isChecked = speakReplies
            setOnCheckedChangeListener { _, checked -> speakReplies = checked }
        }
        panel.addView(label("کلید API فقط روی دستگاه رمزنگاری می‌شود؛ آن را در مخزن یا چت ارسال نکن.", 12, Color.LTGRAY))
        panel.addView(keyField)
        panel.addView(showKey)
        panel.addView(label("مدل OpenRouter", 13, Color.LTGRAY))
        panel.addView(modelField)
        panel.addView(autoSpeak)
        AlertDialog.Builder(this)
            .setTitle("تنظیمات WINNER AI")
            .setView(panel)
            .setPositiveButton("ذخیره") { _, _ ->
                val key = keyField.text.toString().trim()
                val model = modelField.text.toString().trim().ifBlank { "openrouter/auto" }
                try {
                    if (key.isNotBlank()) SecureStore.saveApiKey(this, key)
                    SecureStore.saveModel(this, model)
                    status.text = "تنظیمات ذخیره شد."
                } catch (e: Exception) {
                    status.text = "ذخیره‌سازی ناموفق: ${e.message}"
                }
            }
            .setNeutralButton("حذف کلید") { _, _ ->
                SecureStore.clearApiKey(this)
                status.text = "کلید ذخیره‌شده حذف شد."
            }
            .setNegativeButton("بستن", null)
            .show()
    }

    private fun confirmClearHistory() {
        AlertDialog.Builder(this)
            .setTitle("گفت‌وگوی جدید")
            .setMessage("تمام تاریخچهٔ ذخیره‌شدهٔ این برنامه پاک شود؟")
            .setPositiveButton("پاک کن") { _, _ ->
                history.clear()
                SecureStore.clearHistory(this)
                renderHistory()
                status.text = "تاریخچه پاک شد."
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun showDeviceShortcuts() {
        val items = DeviceShortcuts.available(this)
        AlertDialog.Builder(this)
            .setTitle("میان‌برهای تنظیمات گوشی")
            .setItems(items.map { it.title }.toTypedArray()) { _, which ->
                val selected = items[which]
                AlertDialog.Builder(this)
                    .setMessage("صفحهٔ «${selected.title}» باز شود؟")
                    .setPositiveButton("باز کردن") { _, _ ->
                        runCatching { startActivity(selected.intent) }
                            .onFailure { status.text = "این صفحه در رام دستگاه در دسترس نیست." }
                    }
                    .setNegativeButton("لغو", null)
                    .show()
            }
            .setNegativeButton("بستن", null)
            .show()
    }

    private fun startSpeech() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "سرویس تشخیص گفتار در این دستگاه در دسترس نیست."
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 41)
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
                override fun onError(error: Int) { status.text = "تشخیص گفتار ناموفق بود؛ کد $error." }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!text.isNullOrBlank()) messageInput.setText(text)
                    status.text = "متن آماده است؛ برای ارسال دکمهٔ ارسال را بزن."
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
        runCatching { speech?.startListening(intent) }
            .onFailure { status.text = "شروع میکروفون ناموفق بود: ${it.message}" }
    }

    private fun speakLastAnswer() {
        val last = history.lastOrNull { it.role == "assistant" }?.content
        if (last == null) status.text = "هنوز پاسخی برای خواندن وجود ندارد."
        else if (!ttsReady) status.text = "صدای فارسی در موتور تبدیل متن به گفتار نصب یا پشتیبانی نمی‌شود."
        else speak(last)
    }

    private fun speak(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "winner-ai-${System.currentTimeMillis()}")
    }

    override fun onInit(code: Int) {
        ttsReady = code == TextToSpeech.SUCCESS
        if (ttsReady) {
            val result = tts?.setLanguage(Locale("fa", "IR"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                ttsReady = false
                statusOrNull("صدای فارسی نصب نیست؛ می‌توانی از تنظیمات Text-to-Speech گوشی اضافه‌اش کنی.")
            }
        }
    }

    private fun statusOrNull(text: String) {
        if (::status.isInitialized) status.text = text
    }

    override fun onDestroy() {
        speech?.destroy()
        tts?.stop()
        tts?.shutdown()
        worker.shutdownNow()
        super.onDestroy()
    }
}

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
    private var activeProvider = "openrouter"
    private var activeProtocol = "openai"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeProvider = SecureStore.loadProvider(this)
        activeProtocol = SecureStore.loadProtocol(this)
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
        page.addView(label("دستیار فارسی • نسخه ۰.۴.۰", 12, Color.LTGRAY))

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
            background = rounded(Color.rgb(30, 30, 40), 16f)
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
        quickRow.addView(smallButton("خواندن پاسخ") { speakLastAnswer() })
        page.addView(quickRow)
        val systemRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        systemRow.addView(smallButton("فعال‌سازی «سلام وینر»") { startWakeWord() })
        systemRow.addView(smallButton("توقف میکروفون") { stopWakeWord() })
        systemRow.addView(smallButton("بررسی روت") { checkRootStatus() })
        page.addView(systemRow)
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
            transcript.text = "سلام! من WINNER AI هستم.\nکلید سرویس هوش مصنوعی را از تنظیمات وارد کن و گفت‌وگو را شروع کن."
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
        val key = SecureStore.loadApiKey(this, activeProvider).orEmpty()
        if (key.isNullOrBlank() && activeProvider != "custom") {
            status.text = "ابتدا کلید API سرویس انتخاب‌شده را از تنظیمات ذخیره کن."
            showSettings()
            return
        }
        val model = SecureStore.loadModel(this, activeProvider)
        appendMessage(ChatMessage("user", prompt))
        messageInput.setText("")
        hideKeyboard()
        setBusy(true)
        status.text = "در حال دریافت پاسخ از $model …"
        val snapshot = history.toList()
        worker.execute {
            try {
                val answer = client.complete(key, model, snapshot, activeProvider, activeProtocol, SecureStore.loadBaseUrl(this, activeProvider))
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
        val providerSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("OpenRouter", "AgentRouter.org", "سرویس سفارشی / سرور آفلاین"))
            setSelection(when (activeProvider) { "agentrouter" -> 1; "custom" -> 2; else -> 0 })
        }
        val protocolSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("OpenAI Compatible", "Anthropic Messages (Claude)"))
            setSelection(if (activeProtocol == "anthropic") 1 else 0)
        }
        val baseUrlField = EditText(this).apply {
            hint = "Base URL؛ نمونه: http://127.0.0.1:8080/v1"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setText(SecureStore.loadBaseUrl(this@MainActivity, "custom").orEmpty())
        }
        val providerNameField = EditText(this).apply {
            hint = "نام سرویس سفارشی"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setText(SecureStore.loadProviderName(this@MainActivity))
        }
        val keyField = EditText(this).apply {
            hint = "کلید API سرویس انتخاب‌شده"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setText(SecureStore.loadApiKey(this@MainActivity, activeProvider).orEmpty())
        }
        val modelField = EditText(this).apply {
            hint = "شناسه مدل؛ مثال: gpt-5.5 یا openrouter/auto"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setText(SecureStore.loadModel(this@MainActivity, activeProvider))
        }
        providerSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val provider = when (position) { 1 -> "agentrouter"; 2 -> "custom"; else -> "openrouter" }
                keyField.setText(SecureStore.loadApiKey(this@MainActivity, provider).orEmpty())
                modelField.setText(SecureStore.loadModel(this@MainActivity, provider))
                protocolSpinner.isEnabled = provider == "agentrouter"
                baseUrlField.visibility = if (provider == "custom") View.VISIBLE else View.GONE
                providerNameField.visibility = if (provider == "custom") View.VISIBLE else View.GONE
            }
        }
        protocolSpinner.isEnabled = activeProvider == "agentrouter"
        baseUrlField.visibility = if (activeProvider == "custom") View.VISIBLE else View.GONE
        providerNameField.visibility = if (activeProvider == "custom") View.VISIBLE else View.GONE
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
        panel.addView(label("سرویس‌دهنده", 13, Color.LTGRAY))
        panel.addView(providerSpinner)
        panel.addView(providerNameField)
        panel.addView(baseUrlField)
        panel.addView(label("قالب API (برای AgentRouter)", 13, Color.LTGRAY))
        panel.addView(protocolSpinner)
        panel.addView(label("Base URL برای AgentRouter: OpenAI = https://co.agentrouter.org/v1 | Anthropic = https://co.agentrouter.org", 11, Color.LTGRAY))
        panel.addView(keyField)
        panel.addView(showKey)
        panel.addView(label("شناسه مدل فعال در حساب", 13, Color.LTGRAY))
        panel.addView(modelField)
        panel.addView(label("کلیدها با Android Keystore رمزنگاری و فقط روی همین دستگاه نگهداری می‌شوند.", 11, Color.LTGRAY))
        panel.addView(autoSpeak)
        val discoverModels = Button(this).apply {
            text = "دریافت فهرست مدل‌ها و آزمایش اتصال"
            setOnClickListener {
                val provider = when (providerSpinner.selectedItemPosition) { 1 -> "agentrouter"; 2 -> "custom"; else -> "openrouter" }
                val key = keyField.text.toString().trim()
                val base = if (provider == "custom") baseUrlField.text.toString().trim() else null
                if (key.isBlank() && provider != "custom") { status.text = "ابتدا کلید API را وارد کن."; return@setOnClickListener }
                status.text = "در حال بررسی اتصال و دریافت مدل‌ها…"
                worker.execute {
                    try {
                        val models = client.listModels(key, provider, base)
                        runOnUiThread {
                            if (models.isEmpty()) status.text = "اتصال برقرار شد، اما مدلی در /models برنگشت."
                            else {
                                val selected = modelField.text.toString().trim()
                                AlertDialog.Builder(this@MainActivity).setTitle("مدل‌های در دسترس")
                                    .setItems(models.toTypedArray()) { _, which -> modelField.setText(models[which]) }
                                    .setNegativeButton("بستن", null).show()
                                status.text = "اتصال موفق؛ ${models.size} مدل پیدا شد. مدل موردنظر را انتخاب کن."
                            }
                        }
                    } catch (e: Exception) { runOnUiThread { status.text = "آزمایش اتصال ناموفق: ${e.message}" } }
                }
            }
        }
        panel.addView(discoverModels)
        AlertDialog.Builder(this)
            .setTitle("تنظیمات WINNER AI")
            .setView(panel)
            .setPositiveButton("ذخیره") { _, _ ->
                val provider = when (providerSpinner.selectedItemPosition) { 1 -> "agentrouter"; 2 -> "custom"; else -> "openrouter" }
                val protocol = if (provider == "agentrouter" && protocolSpinner.selectedItemPosition == 1) "anthropic" else "openai"
                val key = keyField.text.toString().trim()
                val defaultModel = if (provider == "agentrouter") {
                    if (protocol == "anthropic") "claude-opus-4-8" else "gpt-5.5"
                } else if (provider == "custom") "local-model" else "openrouter/auto"
                val model = modelField.text.toString().trim().ifBlank { defaultModel }
                try {
                    if (key.isNotBlank()) SecureStore.saveApiKey(this, key, provider)
                    if (provider == "custom") {
                        val baseUrl = baseUrlField.text.toString().trim()
                        require(baseUrl.isNotBlank()) { "Base URL سرویس سفارشی را وارد کن." }
                        // Validate before persisting; HTTP is restricted to loopback by the client.
                        java.net.URI(baseUrl).also { uri ->
                            val host = uri.host?.lowercase() ?: throw IllegalArgumentException("Base URL نامعتبر است.")
                            require(uri.scheme == "https" || (uri.scheme == "http" && host in setOf("localhost", "127.0.0.1", "::1", "10.0.2.2"))) { "HTTPS لازم است؛ HTTP فقط برای آدرس محلی مجاز است." }
                        }
                        SecureStore.saveBaseUrl(this, baseUrl, "custom")
                        SecureStore.saveProviderName(this, providerNameField.text.toString().trim().ifBlank { "سرویس سفارشی" })
                    }
                    SecureStore.saveModel(this, model, provider)
                    SecureStore.saveProvider(this, provider)
                    SecureStore.saveProtocol(this, protocol)
                    activeProvider = provider
                    activeProtocol = protocol
                    status.text = "تنظیمات $provider ذخیره شد؛ مدل $model آماده است."
                } catch (e: Exception) {
                    status.text = "ذخیره‌سازی ناموفق: ${e.message}"
                }
            }
            .setNeutralButton("حذف کلید این سرویس") { _, _ ->
                val provider = when (providerSpinner.selectedItemPosition) { 1 -> "agentrouter"; 2 -> "custom"; else -> "openrouter" }
                SecureStore.clearApiKey(this, provider)
                keyField.setText("")
                status.text = "کلید سرویس انتخاب‌شده حذف شد."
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

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 42 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startWakeWord()
        if (requestCode == 41 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startSpeech()
    }

    private fun startWakeWord() {
        if (android.os.Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            status.text = "فعال‌سازی صوتی به تشخیص‌گر آفلاین اندروید ۱۲ یا بالاتر نیاز دارد؛ روی این دستگاه در دسترس نیست."
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 42)
            status.text = "مجوز میکروفون را بده و دوباره فعال‌سازی را بزن."
            return
        }
        runCatching {
            val intent = Intent(this, WakeWordService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            status.text = "شنوندهٔ «سلام وینر» فعال شد؛ اعلان دائمی روشن است. برای توقف از دکمهٔ توقف یا اعلان استفاده کن."
        }.onFailure { status.text = "شروع فعال‌سازی صوتی ممکن نشد: ${it.message}" }
    }

    private fun stopWakeWord() {
        stopService(Intent(this, WakeWordService::class.java))
        status.text = "شنوندهٔ فعال‌سازی متوقف شد."
    }

    private fun checkRootStatus() {
        status.text = "در حال بررسی مجوز روت…"
        worker.execute {
            val result = runCatching {
                val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
                val output = process.inputStream.bufferedReader().readText().trim()
                val code = process.waitFor()
                if (code == 0 && output.contains("uid=0")) "دسترسی روت فعال است: $output" else "مجوز روت تأیید نشد."
            }.getOrElse { "بررسی روت ناموفق بود: ${it.message}" }
            runOnUiThread { status.text = result }
        }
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
        val onDevice = android.os.Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        speech = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(this) else SpeechRecognizer.createSpeechRecognizer(this)
        speech = speech!!.apply {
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
        status.text = if (onDevice) "تشخیص گفتار روی خود گوشی فعال شد…" else "تشخیص گفتار سیستم فعال شد؛ ممکن است به اینترنت نیاز داشته باشد…"
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            if (android.os.Build.VERSION.SDK_INT >= 23) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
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

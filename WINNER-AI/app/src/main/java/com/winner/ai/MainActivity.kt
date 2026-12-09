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
import android.speech.tts.UtteranceProgressListener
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
    private val backend = BackendClient()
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
    private var autoSendAfterSpeech = false
    private var voiceSessionActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        history.addAll(SecureStore.loadHistory(this))
        tts = TextToSpeech(this, this)
        buildUi()
        renderHistory()
        handleWakeIntent(intent)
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
        header.addView(smallButton("تنظیمات سرور") { showServerSettings() })
        page.addView(header)
        page.addView(label("دستیار فارسی آنلاین • نسخه ۰.۵.۰", 12, Color.LTGRAY))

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
        quickRow.addView(smallButton("کنترل روت امن") { showRootControls() })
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
            transcript.text = "سلام! من WINNER AI هستم.\nاز تنظیمات سرور به پنل مدیریت متصل شو و گفت‌وگو را شروع کن."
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
        val token = SecureStore.loadBackendToken(this)
        if (token.isNullOrBlank()) { showRegistrationDialog(); return }
        val base = SecureStore.loadServerUrl(this)
        appendMessage(ChatMessage("user", prompt))
        messageInput.setText("")
        hideKeyboard()
        setBusy(true)
        status.text = "در حال ارتباط با سرور WINNER AI…"
        val snapshot = history.takeLast(12).toList()
        worker.execute {
            try {
                val answer = backend.chat(base, token, snapshot)
                runOnUiThread {
                    val action = DeviceAction.fromReply(answer.reply)
                    val visibleReply = DeviceAction.cleanReply(answer.reply).ifBlank { "می‌توانم این کار را با اجازهٔ تو انجام بدهم." }
                    appendMessage(ChatMessage("assistant", visibleReply))
                    status.text = "پاسخ از ${answer.provider.ifBlank { "مدل مرکزی" }} • ${answer.model}"
                    setBusy(false)
                    if (speakReplies && ttsReady) speak(visibleReply)
                    if (action != null) confirmDeviceAction(action)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if ((e.message ?: "").contains("Unknown device") || (e.message ?: "").contains("Invalid or expired")) SecureStore.clearBackendSession(this)
                    status.text = e.message ?: "ارتباط با سرور برقرار نشد."
                    setBusy(false)
                }
            }
        }
    }

    private fun showRegistrationDialog() {
        val name = EditText(this).apply { hint = "نام نمایشی (۲ تا ۲۴ نویسه)"; setSingleLine(true); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
        val consent = CheckBox(this).apply { text = "می‌پذیرم پیام‌ها برای تولید پاسخ به سرور محلی/میزبان و ارائه‌دهندهٔ هوش مصنوعی انتخاب‌شده در پنل مدیریت ارسال شوند."; setTextColor(Color.WHITE) }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 8); addView(name); addView(consent) }
        AlertDialog.Builder(this).setTitle("اتصال به WINNER AI").setMessage("برای استفاده از مدل مرکزی، یک نام انتخاب کن و اطلاعیهٔ پردازش ابری را بخوان.").setView(panel)
            .setPositiveButton("ثبت و اتصال") { _, _ ->
                val display = name.text.toString().trim()
                if (display.length !in 2..24 || !consent.isChecked) { status.text = "نام معتبر و تأیید اطلاعیه لازم است."; return@setPositiveButton }
                status.text = "در حال ثبت دستگاه در سرور…"
                worker.execute {
                    try {
                        val base = SecureStore.loadServerUrl(this)
                        val cfg = backend.config(base)
                        if (!cfg.registrationOpen) throw IllegalStateException("ثبت‌نام در پنل مدیریت بسته شده است.")
                        val (id, token) = backend.register(base, display)
                        SecureStore.saveBackendSession(this, id, token)
                        runOnUiThread { status.text = "دستگاه به سرور متصل شد. مدل: ${cfg.model.ifBlank { "مدل پیش‌فرض پنل" }}" }
                    } catch (e: Exception) { runOnUiThread { status.text = "اتصال ناموفق: ${e.message}" } }
                }
            }.setNegativeButton("فعلاً نه", null).show()
    }

    private fun showServerSettings() {
        val url = EditText(this).apply { hint = "آدرس سرور؛ پیش‌فرض: http://127.0.0.1:8000"; setSingleLine(true); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); setText(SecureStore.loadServerUrl(this@MainActivity)) }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 4); addView(label("آدرس سروری که پنل مدیریت روی آن اجرا می‌شود", 13, Color.LTGRAY)); addView(url) }
        AlertDialog.Builder(this).setTitle("اتصال به پنل مدیریت").setView(panel)
            .setPositiveButton("ذخیره و آزمایش") { _, _ ->
                val value = url.text.toString().trim().trimEnd('/')
                try {
                    val uri = java.net.URI(value)
                    require(uri.host != null && (uri.scheme == "https" || (uri.scheme == "http" && uri.host.lowercase() in setOf("127.0.0.1", "localhost", "10.0.2.2")))) { "برای سرور راه دور HTTPS لازم است؛ HTTP فقط برای localhost مجاز است." }
                    SecureStore.saveServerUrl(this, value)
                    status.text = "در حال آزمایش اتصال…"
                    worker.execute { try { val cfg = backend.config(value); runOnUiThread { status.text = if (cfg.maintenance) "سرور در حالت تعمیر است." else "اتصال موفق • ${cfg.provider} / ${cfg.model} ${cfg.announcement}" } } catch (e: Exception) { runOnUiThread { status.text = "اتصال ناموفق: ${e.message}" } } }
                } catch (e: Exception) { status.text = "نشانی نامعتبر: ${e.message}" }
            }.setNeutralButton("ثبت دستگاه / موافقت با پردازش") { _, _ -> showRegistrationDialog() }
            .setNegativeButton("قطع اتصال") { _, _ -> SecureStore.clearBackendSession(this); status.text = "نشست سرور پاک شد." }.show()
    }

    private fun confirmDeviceAction(action: DeviceAction) {
        AlertDialog.Builder(this).setTitle(action.title).setMessage(action.confirmation + "\n\nاین اقدام فقط پس از تأیید تو اجرا می‌شود.")
            .setPositiveButton("تأیید و اجرا") { _, _ ->
                when (action) {
                    DeviceAction.OPEN_WIFI_SETTINGS -> startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))
                    DeviceAction.OPEN_BLUETOOTH_SETTINGS -> startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
                    DeviceAction.OPEN_DISPLAY_SETTINGS -> startActivity(Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS))
                    else -> {
                        status.text = "در حال اجرای اقدام مجاز…"
                        worker.execute {
                            val result = runCatching { when (action) {
                                DeviceAction.READ_DEVICE_INFO -> RootControl.deviceSummary()
                                DeviceAction.ANIMATIONS_HALF -> RootControl.setAnimations(true)
                                DeviceAction.ANIMATIONS_NORMAL -> RootControl.setAnimations(false)
                                else -> "اقدام پشتیبانی نمی‌شود."
                            } }.fold({ it }, { "عملیات انجام نشد: ${it.message}" })
                            runOnUiThread { status.text = result }
                        }
                    }
                }
            }.setNegativeButton("لغو", null).show()
    }

    private fun showRootControls() {
        val actions = arrayOf("نمایش وضعیت روت و مشخصات گوشی", "افزایش سرعت انیمیشن‌ها به ۰٫۵ برابر", "بازگردانی انیمیشن‌ها به حالت عادی")
        AlertDialog.Builder(this).setTitle("کنترل روت محدود و امن").setItems(actions) { _, which ->
            val message = when (which) { 0 -> "فقط اطلاعات دستگاه خوانده می‌شود."; 1 -> "سه مقیاس انیمیشن اندروید به ۰٫۵ تغییر می‌کند؛ هیچ پارتیشن یا فایل سیستمی تغییر نمی‌کند."; else -> "سه مقیاس انیمیشن به مقدار عادی ۱ بازمی‌گردد." }
            AlertDialog.Builder(this).setMessage(message).setPositiveButton("تأیید و اجرا") { _, _ ->
                status.text = "در حال اجرای عملیات مجاز روت…"
                worker.execute { val result = runCatching { when (which) { 0 -> RootControl.deviceSummary(); 1 -> RootControl.setAnimations(true); else -> RootControl.setAnimations(false) } }.fold({ it }, { "عملیات انجام نشد: ${it.message}" }); runOnUiThread { status.text = result } }
            }.setNegativeButton("لغو", null).show()
        }.setNegativeButton("بستن", null).show()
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
        if (requestCode == 42 && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) startWakeWord()
        if (requestCode == 41 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startSpeech()
    }

    private fun startWakeWord() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "سرویس تشخیص گفتار آنلاین در دستگاه در دسترس نیست."
            return
        }
        val missing = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) missing.add(Manifest.permission.RECORD_AUDIO)
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) missing.add(Manifest.permission.POST_NOTIFICATIONS)
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 42)
            status.text = "برای فعال‌سازی شنونده، مجوز میکروفون و اعلان لازم است."
            return
        }
        runCatching {
            val intent = Intent(this, WakeWordService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            status.text = "شنوندهٔ «سلام وینر» فعال شد؛ اعلان دائمی روشن است. برای توقف از دکمهٔ توقف یا اعلان استفاده کن."
        }.onFailure { status.text = "شروع فعال‌سازی صوتی ممکن نشد: ${it.message}" }
    }

    private fun stopWakeWord() {
        voiceSessionActive = false
        autoSendAfterSpeech = false
        stopService(Intent(this, WakeWordService::class.java))
        runCatching { speech?.cancel(); tts?.stop() }
        status.text = "شنوندهٔ بیدارباش و مکالمهٔ صوتی متوقف شد."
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
        speech = SpeechRecognizer.createSpeechRecognizer(this)
        speech = speech!!.apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { status.text = "گوش می‌دهم…" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { status.text = "در حال تبدیل گفتار…" }
                override fun onError(error: Int) { autoSendAfterSpeech = false; status.text = "تشخیص گفتار ناموفق بود؛ کد $error." }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!text.isNullOrBlank()) messageInput.setText(text)
                    if (autoSendAfterSpeech && !text.isNullOrBlank()) {
                        autoSendAfterSpeech = false
                        status.text = "فرمان صوتی دریافت شد؛ در حال ارسال…"
                        sendMessage()
                    } else status.text = "متن آماده است؛ برای ارسال دکمهٔ ارسال را بزن."
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        status.text = "تشخیص گفتار آنلاین فعال شد؛ صدای ورودی به سرویس تشخیص گفتار سیستم ارسال می‌شود…"
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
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
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onError(utteranceId: String?) { runOnUiThread { if (voiceSessionActive) status.text = "پخش پاسخ صوتی ناموفق بود." } }
                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        if (voiceSessionActive && !busy) {
                            status.text = "گوش می‌دهم؛ برای پایان مکالمه «توقف میکروفون» را بزن."
                            startSpeech()
                        }
                    }
                }
            })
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

    private fun handleWakeIntent(source: Intent?) {
        if (source?.action == "com.winner.ai.WAKE_TRIGGERED") {
            source.action = null
            stopService(Intent(this, WakeWordService::class.java))
            voiceSessionActive = true
            autoSendAfterSpeech = true
            status.text = "عبارت بیدارباش تشخیص داده شد؛ فرمانت را بگو."
            window.decorView.post { startSpeech() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
    }

    override fun onDestroy() {
        voiceSessionActive = false
        speech?.destroy()
        tts?.stop()
        tts?.shutdown()
        worker.shutdownNow()
        super.onDestroy()
    }
}

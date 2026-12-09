package com.winner.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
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
    private lateinit var transcript: LinearLayout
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
            setPadding(dp(18), dp(14), dp(18), dp(12))
            setBackgroundColor(Color.rgb(8, 10, 15))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(12)) }
        val mark = ImageView(this).apply { setImageResource(com.winner.ai.R.drawable.ic_launcher); scaleType = ImageView.ScaleType.CENTER_CROP }
        header.addView(mark, LinearLayout.LayoutParams(dp(46), dp(46)))
        val brandBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(11), 0, 0, 0) }
        brandBox.addView(label("WINNER AI", 21, Color.WHITE).apply { setTypeface(typeface, Typeface.BOLD) })
        brandBox.addView(label("PERSONAL INTELLIGENCE  /  ONLINE", 9, Color.rgb(135, 148, 166)))
        header.addView(brandBox, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(smallButton("سرور ⚙") { showServerSettings() })
        page.addView(header)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = panel(Color.rgb(22, 25, 34), Color.rgb(95, 31, 47), 20f)
        }
        hero.addView(label("دستیار هوشمند فارسی", 18, Color.WHITE).apply { setTypeface(typeface, Typeface.BOLD) })
        hero.addView(label("مکالمهٔ فارسی، فرمان صوتی و اتصال امن به مدل مرکزی", 12, Color.rgb(172, 181, 194)))
        status = label("●  آماده‌به‌کار", 11, Color.rgb(105, 220, 166)).apply { setPadding(0, dp(10), 0, 0) }
        hero.addView(status)
        page.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val sectionHead = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(4), dp(2), dp(8)) }
        sectionHead.addView(label("گفت‌وگوی شما", 15, Color.WHITE).apply { setTypeface(typeface, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f))
        sectionHead.addView(label("ENCRYPTED LOCAL HISTORY", 9, Color.rgb(112, 124, 142)))
        page.addView(sectionHead)
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false; setPadding(0, 0, 0, dp(8)); overScrollMode = View.OVER_SCROLL_NEVER }
        transcript = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(10)) }
        scroll.addView(transcript)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val composer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)); background = panel(Color.rgb(19, 23, 32), Color.rgb(43, 51, 65), 20f) }
        val inputRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        messageInput = EditText(this).apply {
            hint = "پیامت را اینجا بنویس…"; setTextColor(Color.WHITE); setHintTextColor(Color.rgb(120, 132, 150)); setPadding(dp(12), dp(10), dp(12), dp(10)); minLines = 1; maxLines = 4
            gravity = Gravity.TOP or Gravity.RIGHT; textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = rounded(Color.rgb(29, 34, 45), 14f)
        }
        inputRow.addView(messageInput, LinearLayout.LayoutParams(0, -2, 1f))
        inputRow.addView(smallButton("🎙") { startSpeech() })
        composer.addView(inputRow)
        sendButton = actionButton("ارسال پیام  ➤") { sendMessage() }
        composer.addView(sendButton, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
        page.addView(composer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(9), 0, 0) }
        tools.addView(smallButton("＋ گفت‌وگوی جدید") { confirmClearHistory() }, LinearLayout.LayoutParams(0, -2, 1f))
        tools.addView(smallButton("میان‌برها") { showDeviceShortcuts() }, LinearLayout.LayoutParams(0, -2, 1f))
        tools.addView(smallButton("کنترل روت") { showRootControls() }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(tools)
        val voice = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) }
        voice.addView(smallButton("▶ سلام وینر") { startWakeWord() }, LinearLayout.LayoutParams(0, -2, 1f))
        voice.addView(smallButton("■ توقف میکروفون") { stopWakeWord() }, LinearLayout.LayoutParams(0, -2, 1f))
        voice.addView(smallButton("خواندن پاسخ") { speakLastAnswer() }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(voice)
        setContentView(page)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun panel(color: Int, stroke: Int, radius: Float) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius.toInt()).toFloat(); setStroke(dp(1), stroke)
    }

    private fun label(text: String, size: Int, color: Int) = TextView(this).apply {
        this.text = text; textSize = size.toFloat(); setTextColor(color)
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG; gravity = Gravity.RIGHT
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius.toInt()).toFloat() }

    private fun smallButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 11f; isAllCaps = false; minHeight = dp(42); minimumHeight = dp(42)
        setTextColor(Color.rgb(207, 216, 228)); background = panel(Color.rgb(25, 30, 40), Color.rgb(54, 64, 81), 13f)
        setPadding(dp(7), 0, dp(7), 0); stateListAnimator = null; setOnClickListener { action() }
    }

    private fun actionButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 14f; isAllCaps = false; setTextColor(Color.WHITE)
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.rgb(213, 37, 66), Color.rgb(151, 24, 48))).apply { cornerRadius = dp(14).toFloat() }
        stateListAnimator = null; setOnClickListener { action() }
    }

    private fun renderHistory() {
        transcript.removeAllViews()
        if (history.isEmpty()) {
            val welcome = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(22), dp(18), dp(22)); background = panel(Color.rgb(18, 23, 32), Color.rgb(55, 64, 80), 18f) }
            welcome.addView(label("خوش آمدی 👋", 20, Color.WHITE).apply { setTypeface(typeface, Typeface.BOLD) })
            welcome.addView(label("من WINNER AI هستم. هر پرسشی داری بنویس یا با میکروفون صحبت کن. برای شروع، اتصال سرور را از دکمهٔ بالای صفحه تنظیم کن.", 14, Color.rgb(178, 188, 202)).apply { setPadding(0, dp(10), 0, 0); gravity = Gravity.RIGHT })
            transcript.addView(welcome, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            return
        }
        history.forEach { item ->
            val user = item.role == "user"
            val bubble = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(11), dp(14), dp(11)); background = panel(if (user) Color.rgb(48, 28, 39) else Color.rgb(20, 26, 36), if (user) Color.rgb(116, 42, 62) else Color.rgb(48, 61, 78), 16f) }
            bubble.addView(label(if (user) "شما" else "✦  WINNER AI", 11, if (user) Color.rgb(255, 125, 148) else Color.rgb(105, 205, 166)).apply { setTypeface(typeface, Typeface.BOLD) })
            bubble.addView(label(item.content, 14, Color.rgb(235, 239, 245)).apply { setPadding(0, dp(6), 0, 0); gravity = Gravity.RIGHT; setTextIsSelectable(true); textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
            val params = LinearLayout.LayoutParams(if (user) (resources.displayMetrics.widthPixels * 0.84f).toInt() else -1, -2).apply { bottomMargin = dp(9); if (user) gravity = Gravity.END }
            transcript.addView(bubble, params)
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
        val dialRequest = Regex("""(?:تماس\s*(?:بگیر|برقرار\s*کن)\s*(?:با)?|به\s*شماره|شماره)\s*([+0-9۰-۹][+0-9۰-۹()\-\s]{5,20})""", RegexOption.IGNORE_CASE).find(prompt)
        if (dialRequest != null) {
            confirmDialNumber(dialRequest.groupValues[1])
            return
        }
        if (prompt.contains("مخاطبین") || prompt.contains("دفترچه تلفن")) {
            AlertDialog.Builder(this).setTitle("باز کردن مخاطبین")
                .setMessage("برنامهٔ مخاطبین سیستم باز شود؟ انتخاب مخاطب و شروع تماس فقط با اقدام خودت انجام می‌شود.")
                .setPositiveButton("باز کردن") { _, _ ->
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.provider.ContactsContract.Contacts.CONTENT_URI)) }
                        .onFailure { status.text = "برنامهٔ مخاطبین در دسترس نیست." }
                }.setNegativeButton("لغو", null).show()
            return
        }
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

    private fun confirmDialNumber(raw: String) {
        val persian = "۰۱۲۳۴۵۶۷۸۹"
        val arabic = "٠١٢٣٤٥٦٧٨٩"
        val number = raw.map { ch ->
            when {
                ch in persian -> ('0'.code + persian.indexOf(ch)).toChar()
                ch in arabic -> ('0'.code + arabic.indexOf(ch)).toChar()
                else -> ch
            }
        }.filter { it.isDigit() || it == '+' }.joinToString("")
        if (number.count { it.isDigit() } !in 7..15) {
            status.text = "شمارهٔ تلفن معتبر تشخیص داده نشد."
            return
        }
        AlertDialog.Builder(this).setTitle("تأیید تماس")
            .setMessage("شمارهٔ $number در شماره‌گیر اندروید باز شود؟ برنامه خودش تماس را برقرار نمی‌کند.")
            .setPositiveButton("باز کردن شماره‌گیر") { _, _ ->
                runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))) }
                    .onFailure { status.text = "شماره‌گیر سیستم در دسترس نیست." }
            }.setNegativeButton("لغو", null).show()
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
            status.text = "شنوندهٔ «سلام وینر» در پس‌زمینه فعال شد؛ اعلان دائمی روشن است. پس از بیدارباش، صفحهٔ دستیار برای ادامهٔ مکالمه باز می‌شود."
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

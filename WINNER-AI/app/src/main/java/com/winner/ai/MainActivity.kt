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
    private var voicePanel: VoiceAssistantPanel? = null
    private var appInitialized = false

    private fun requiredStartupPermissions(): Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (android.os.Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    private fun hasRequiredStartupPermissions(): Boolean = requiredStartupPermissions().all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (hasRequiredStartupPermissions()) initializeApp() else showStartupPermissionGate()
    }

    override fun onResume() {
        super.onResume()
        if (!appInitialized && hasRequiredStartupPermissions()) initializeApp()
    }

    private fun initializeApp() {
        if (appInitialized || !hasRequiredStartupPermissions()) return
        appInitialized = true
        history.addAll(SecureStore.loadHistory(this))
        tts = TextToSpeech(this, this)
        buildUi()
        renderHistory()
        handleWakeIntent(intent)
    }

    private fun showStartupPermissionGate() {
        val missing = requiredStartupPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(26), dp(28), dp(26), dp(28))
            setBackgroundColor(Color.rgb(7, 9, 15))
        }
        root.addView(label("راه‌اندازی اولیه WINNER AI", 24, Color.WHITE).apply {
            setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
        })
        root.addView(label("برای ورود به برنامه، مجوزهای ضروری زیر باید تأیید شوند:", 15, Color.LTGRAY).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(14))
        })
        if (Manifest.permission.RECORD_AUDIO in missing) root.addView(label("• میکروفون: تشخیص گفتار و مکالمه صوتی", 14, Color.WHITE).apply { gravity = Gravity.RIGHT; setPadding(0, dp(5), 0, dp(5)) })
        if (Manifest.permission.POST_NOTIFICATIONS in missing) root.addView(label("• اعلان‌ها: نمایش وضعیت سرویس بیدارباش پس‌زمینه", 14, Color.WHITE).apply { gravity = Gravity.RIGHT; setPadding(0, dp(5), 0, dp(5)) })
        root.addView(label("WINNER AI تا زمان تأیید همه مجوزهای ضروری وارد محیط اصلی نمی‌شود. مجوزها فقط برای قابلیت‌های توضیح‌داده‌شده استفاده می‌شوند.", 12, Color.rgb(160, 172, 190)).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(18))
        })
        val retry = Button(this).apply {
            text = "تأیید مجوزهای ضروری"; isAllCaps = false
            setOnClickListener {
                val permanentlyDenied = missing.any { permission ->
                    getSharedPreferences("startup_permissions", MODE_PRIVATE).getBoolean("asked_$permission", false) &&
                        !ActivityCompat.shouldShowRequestPermissionRationale(this@MainActivity, permission)
                }
                if (permanentlyDenied) {
                    startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                } else {
                    missing.forEach { getSharedPreferences("startup_permissions", MODE_PRIVATE).edit().putBoolean("asked_$it", true).apply() }
                    ActivityCompat.requestPermissions(this@MainActivity, missing.toTypedArray(), 1001)
                }
            }
        }
        root.addView(retry, LinearLayout.LayoutParams(-1, dp(52)))
        val exit = Button(this).apply { text = "خروج از برنامه"; isAllCaps = false; setOnClickListener { finish() } }
        root.addView(exit, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })
        setContentView(root)
    }

    private fun buildUi() {
        val bg = Color.rgb(7, 9, 15)
        val surface = Color.rgb(17, 21, 31)
        val muted = Color.rgb(143, 154, 174)
        val accent = Color.rgb(239, 52, 83)
        fun space(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }
        fun heading(text: String, size: Int = 15) = label(text, size, Color.WHITE).apply { setTypeface(typeface, Typeface.BOLD) }
        fun glass(color: Int = surface, radius: Float = 22f) = panel(color, Color.rgb(48, 57, 75), radius).also { }
        fun chip(text: String, color: Int = muted) = TextView(this).apply {
            this.text = text; textSize = 10f; setTextColor(color); gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7)); background = rounded(Color.rgb(27, 33, 46), 30f)
        }
        fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun feature(title: String, subtitle: String, symbol: String, enabled: Boolean, action: () -> Unit): View {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(8), dp(10), dp(8), dp(10))
                background = glass(Color.rgb(18, 23, 34), 17f); elevation = dp(5).toFloat(); isClickable = true; isFocusable = true
                setOnClickListener { action() }
            }
            box.addView(label(symbol, 21, if (enabled) accent else Color.rgb(111, 124, 145)).apply { gravity = Gravity.CENTER })
            box.addView(label(title, 11, Color.WHITE).apply { gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(4), 0, 0) })
            box.addView(label(subtitle, 9, muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) })
            return box
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10)); setBackgroundColor(bg)
        }
        val header = row().apply { setPadding(0, dp(3), 0, dp(12)) }
        val mark = ImageView(this).apply { setImageResource(com.winner.ai.R.drawable.ic_launcher); scaleType = ImageView.ScaleType.CENTER_CROP }
        header.addView(mark, LinearLayout.LayoutParams(dp(48), dp(48)))
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(11), 0, 0, 0) }
        brand.addView(heading("WINNER AI", 20))
        brand.addView(label("PERSONAL AI  •  YOUR CONTROL CENTER", 8, muted))
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(smallButton("تنظیمات سرور  ⚙") { showServerSettings() })
        root.addView(header)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(14), dp(13), dp(14))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(48, 17, 31), Color.rgb(25, 23, 39), Color.rgb(14, 25, 39))).apply {
                cornerRadius = dp(25).toFloat(); setStroke(dp(1), Color.rgb(105, 43, 64))
            }
            elevation = dp(12).toFloat()
        }
        val heroText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        heroText.addView(chip("نسخهٔ هوشمند شخصی  /  ONLINE", Color.rgb(255, 139, 158)))
        heroText.addView(space(9))
        heroText.addView(heading("همیشه یک قدم جلوتر", 19))
        heroText.addView(label("دستیار فارسی برای گفت‌وگو، صدا و کنترل دستگاه", 11, Color.rgb(190, 197, 211)).apply { setPadding(0, dp(6), 0, dp(8)) })
        status = label("●  آمادهٔ اتصال", 10, Color.rgb(105, 225, 174))
        heroText.addView(status)
        hero.addView(heroText, LinearLayout.LayoutParams(0, -2, 1f))
        hero.addView(WinnerOrbView(this), LinearLayout.LayoutParams(dp(116), dp(116)))
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val featureRow = row().apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(12)) }
        featureRow.addView(feature("گفت‌وگو", "چت هوشمند", "✦", true) { messageInput.requestFocus() }, LinearLayout.LayoutParams(0, dp(88), 1f).apply { marginEnd = dp(6) })
        featureRow.addView(feature("مکالمه", "دستیار صوتی", "◉", true) { showVoiceAssistant() }, LinearLayout.LayoutParams(0, dp(88), 1f).apply { marginEnd = dp(6) })
        featureRow.addView(feature("بیدارباش", "سلام وینر", "⌁", true) { showVoiceAssistant() }, LinearLayout.LayoutParams(0, dp(88), 1f).apply { marginEnd = dp(6) })
        featureRow.addView(feature("دستگاه", "ابزارها", "⌘", true) { showDeviceShortcuts() }, LinearLayout.LayoutParams(0, dp(88), 1f))
        root.addView(featureRow)

        val chatHead = row().apply { setPadding(dp(2), dp(1), dp(2), dp(8)) }
        chatHead.addView(heading("فضای گفت‌وگو", 15), LinearLayout.LayoutParams(0, -2, 1f))
        chatHead.addView(chip("LOCAL HISTORY  •  PRIVATE"))
        root.addView(chatHead)

        val chatSurface = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8))
            background = glass(Color.rgb(13, 17, 26), 22f); elevation = dp(5).toFloat()
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false; overScrollMode = View.OVER_SCROLL_NEVER }
        transcript = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(2), dp(4), dp(2), dp(8)) }
        scroll.addView(transcript)
        chatSurface.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(chatSurface, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = dp(10) })

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(11), dp(10), dp(11), dp(10))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(28, 33, 46), Color.rgb(17, 21, 31))).apply {
                cornerRadius = dp(21).toFloat(); setStroke(dp(1), Color.rgb(62, 70, 88))
            }
            elevation = dp(8).toFloat()
        }
        val composeTop = row().apply { gravity = Gravity.CENTER_VERTICAL }
        composeTop.addView(chip("پیام جدید", Color.rgb(255, 143, 161)))
        composeTop.addView(label("متن یا صدایت را وارد کن", 10, muted).apply { setPadding(dp(8), 0, 0, 0) })
        composer.addView(composeTop)
        composer.addView(space(8))
        val inputRow = row()
        messageInput = EditText(this).apply {
            hint = "از WINNER هر چیزی بپرس…"; setTextColor(Color.WHITE); setHintTextColor(Color.rgb(115, 128, 149))
            setPadding(dp(13), dp(11), dp(13), dp(11)); minLines = 1; maxLines = 3
            gravity = Gravity.TOP or Gravity.RIGHT; textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = rounded(Color.rgb(31, 37, 50), 15f)
        }
        inputRow.addView(messageInput, LinearLayout.LayoutParams(0, -2, 1f))
        inputRow.addView(smallButton("🎙") { startSpeech() }.apply { textSize = 17f }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(7) })
        composer.addView(inputRow)
        sendButton = actionButton("ارسال پیام   ➤") { sendMessage() }
        composer.addView(sendButton, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
        root.addView(composer, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val dock = row().apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) }
        dock.addView(smallButton("＋ جدید") { confirmClearHistory() }, LinearLayout.LayoutParams(0, dp(43), 1f).apply { marginEnd = dp(5) })
        dock.addView(smallButton("⌘ میان‌برها") { showDeviceShortcuts() }, LinearLayout.LayoutParams(0, dp(43), 1f).apply { marginEnd = dp(5) })
        dock.addView(smallButton("◉ دستیار صوتی") { showVoiceAssistant() }, LinearLayout.LayoutParams(0, dp(43), 1f).apply { marginEnd = dp(5) })
        dock.addView(smallButton("⚙ روت") { showRootControls() }, LinearLayout.LayoutParams(0, dp(43), 1f))
        root.addView(dock)
        val future = label("در مسیر توسعه: حافظهٔ هوشمند  •  اتوماسیون  •  ابزارهای بیشتر  •  اتصال‌های جدید", 9, Color.rgb(91, 103, 123)).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(7), 0, 0)
        }
        root.addView(future)
        setContentView(root)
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
        if (requestCode == 1001) {
            if (hasRequiredStartupPermissions()) initializeApp() else showStartupPermissionGate()
            return
        }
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
            status.text = "شنوندهٔ «سلام وینر» در پس‌زمینه فعال شد؛ اعلان دائمی روشن است. برای بازشدن دستیار، اعلان بیدارباش را لمس کن."; voicePanel?.setStatus("بیدارباش فعال است؛ عبارت «سلام وینر» را بگو. این حالت می‌تواند باتری مصرف کند و بسته به موتور گفتار از اینترنت استفاده کند.")
        }.onFailure { status.text = "شروع فعال‌سازی صوتی ممکن نشد: ${it.message}" }
    }

    private fun stopWakeWord() {
        voiceSessionActive = false
        autoSendAfterSpeech = false
        stopService(Intent(this, WakeWordService::class.java))
        runCatching { speech?.cancel(); tts?.stop() }
        status.text = "شنوندهٔ بیدارباش و مکالمهٔ صوتی متوقف شد."; voicePanel?.setStatus("شنونده و مکالمه متوقف شدند.")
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
        speech = if (android.os.Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this@MainActivity)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        } else SpeechRecognizer.createSpeechRecognizer(this)
        speech = speech!!.apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { status.text = "گوش می‌دهم…"; voicePanel?.setStatus("گوش می‌دهم؛ فرمانت را بگو.") }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { status.text = "در حال تبدیل گفتار…"; voicePanel?.setStatus("در حال تشخیص گفتار…") }
                override fun onError(error: Int) { autoSendAfterSpeech = false; status.text = "تشخیص گفتار ناموفق بود؛ کد $error."; voicePanel?.setStatus("تشخیص گفتار ناموفق بود؛ دوباره تلاش کن.") }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!text.isNullOrBlank()) { messageInput.setText(text); voicePanel?.setTranscript(text) }
                    if (autoSendAfterSpeech && !text.isNullOrBlank()) {
                        autoSendAfterSpeech = false
                        status.text = "فرمان صوتی دریافت شد؛ در حال ارسال…"; voicePanel?.setStatus("فرمان دریافت شد؛ در حال پردازش…")
                        sendMessage()
                    } else {
                        status.text = "متن آماده است؛ برای ارسال دکمهٔ ارسال را بزن."
                        voicePanel?.setStatus("متن تشخیص داده شد؛ ویرایش و ارسال کن.")
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        status.text = "تشخیص گفتار سیستم فعال شد؛ در صورت پشتیبانی، پردازش روی دستگاه انجام می‌شود…"
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, android.os.Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this@MainActivity))
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        runCatching { speech?.startListening(intent) }
            .onFailure { status.text = "شروع میکروفون ناموفق بود: ${it.message}" }
    }

    private fun showVoiceAssistant() {
        if (voicePanel != null) { voicePanel?.show(); return }
        voicePanel = VoiceAssistantPanel(this, object : VoiceAssistantPanel.Listener {
            override fun onListen() { voiceSessionActive=true; autoSendAfterSpeech=true; startSpeech() }
            override fun onStop() {
                voiceSessionActive=false; autoSendAfterSpeech=false
                runCatching { speech?.cancel(); tts?.stop() }
                status.text="مکالمهٔ صوتی متوقف شد."
                voicePanel?.setStatus("میکروفون مکالمه متوقف شد.")
            }
            override fun onSend(text:String) { messageInput.setText(text); sendMessage() }
            override fun onSpeakText(text:String) {
                if (!ttsReady) { voicePanel?.setStatus("موتور گفتار آماده نیست؛ از تنظیمات موتور و صدا استفاده کن."); return }
                voiceSessionActive=false
                tts?.stop()
                voicePanel?.setStatus("در حال خواندن متن واردشده…")
                speak(text)
            }
            override fun onSpeakLast() { speakLastAnswer() }
            override fun onStartWakeWord() { startWakeWord() }
            override fun onStopWakeWord() { stopWakeWord() }
            override fun onTtsSettings() { showTtsVoiceSettings() }
            override fun onVoiceSettings() { showVoiceTuningDialog() }
            override fun onDismiss() {
                voiceSessionActive=false; autoSendAfterSpeech=false
                runCatching { speech?.cancel(); tts?.stop() }
                voicePanel=null
            }
        })
        voicePanel?.show()
    }

    private fun showTtsVoiceSettings() {
        val voices=tts?.voices?.toList().orEmpty().sortedWith(
            compareBy<android.speech.tts.Voice> { if(it.locale.language=="fa") 0 else 1 }
                .thenBy { it.locale.displayName }.thenBy { it.name }
        )
        val labels=voices.map { it.locale.displayName+" — "+it.name+(if(it.isNetworkConnectionRequired) " • آنلاین" else " • آفلاین") }.toTypedArray()
        val builder=AlertDialog.Builder(this).setTitle("موتور و صدای گفتار")
        if(labels.isNotEmpty()) builder.setItems(labels) { _,which ->
            val selected=voices[which]
            runCatching {
                tts?.voice=selected; tts?.setLanguage(selected.locale); ttsReady=true
                getSharedPreferences("winner_voice",MODE_PRIVATE).edit().putString("voice_name",selected.name).apply()
                status.text="صدای "+selected.locale.displayName+" انتخاب شد."
                voicePanel?.setStatus("صدای "+selected.locale.displayName+" فعال شد.")
            }.onFailure { status.text="انتخاب صدا ناموفق بود: "+it.message }
        } else builder.setMessage("موتور فعلی صدای قابل انتخابی گزارش نکرده است؛ از تنظیمات اندروید یک موتور گفتار نصب کن.")
        builder.setNeutralButton("تنظیمات موتورهای گفتار") { _,_ -> runCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) } }
        builder.setPositiveButton("نصب داده‌های صوتی") { _,_ -> runCatching { startActivity(Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) } }
        builder.setNegativeButton("بستن",null).show()
    }

    private fun showVoiceTuningDialog() {
        val prefs=getSharedPreferences("winner_voice",MODE_PRIVATE)
        val speed=android.widget.SeekBar(this).apply { max=18; progress=((prefs.getFloat("speech_rate",1f)-.55f)*20f).toInt().coerceIn(0,18) }
        val pitch=android.widget.SeekBar(this).apply { max=18; progress=((prefs.getFloat("speech_pitch",1f)-.55f)*20f).toInt().coerceIn(0,18) }
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(4))
            addView(label("سرعت خواندن",13,Color.WHITE)); addView(speed)
            addView(label("زیر و بمی صدا",13,Color.WHITE)); addView(pitch)
        }
        AlertDialog.Builder(this).setTitle("تنظیم صدای WINNER").setView(box)
            .setPositiveButton("ذخیره") { _,_ ->
                val rate=.55f+speed.progress/20f; val tone=.55f+pitch.progress/20f
                prefs.edit().putFloat("speech_rate",rate).putFloat("speech_pitch",tone).apply()
                tts?.setSpeechRate(rate); tts?.setPitch(tone); status.text="سرعت و تُن صدا ذخیره شد."
            }
            .setNeutralButton("بازنشانی") { _,_ ->
                prefs.edit().putFloat("speech_rate",1f).putFloat("speech_pitch",1f).apply()
                tts?.setSpeechRate(1f); tts?.setPitch(1f)
            }.setNegativeButton("لغو",null).show()
    }

    private fun speakLastAnswer() {
        val last = history.lastOrNull { it.role == "assistant" }?.content
        if (last == null) status.text = "هنوز پاسخی برای خواندن وجود ندارد."
        else if (!ttsReady) status.text = "صدای فارسی در موتور تبدیل متن به گفتار نصب یا پشتیبانی نمی‌شود."
        else speak(last)
    }

    private fun speak(text: String) {
        if (!ttsReady || text.isBlank()) return
        val chunks = mutableListOf<String>()
        var remaining = text.trim()
        while (remaining.length > 3300) {
            var cut = remaining.lastIndexOfAny(charArrayOf('。', '؟', '?', '!', '.', '\n'), 3300)
            if (cut < 1200) cut = remaining.lastIndexOf(' ', 3300)
            if (cut < 1) cut = 3300
            chunks.add(remaining.substring(0, cut + 1).trim())
            remaining = remaining.substring(cut + 1).trim()
        }
        if (remaining.isNotBlank()) chunks.add(remaining)
        val prefix = "winner-ai-${System.currentTimeMillis()}"
        chunks.forEachIndexed { index, chunk ->
            val marker = if (index == chunks.lastIndex) "final" else "part"
            tts?.speak(chunk, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                null, "$prefix-$index-$marker")
        }
    }

    override fun onInit(code: Int) {
        ttsReady = code == TextToSpeech.SUCCESS
        if (ttsReady) {
            val voicePrefs=getSharedPreferences("winner_voice",MODE_PRIVATE)
            tts?.setSpeechRate(voicePrefs.getFloat("speech_rate",1f))
            tts?.setPitch(voicePrefs.getFloat("speech_pitch",1f))
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onError(utteranceId: String?) { runOnUiThread { if (voiceSessionActive) status.text = "پخش پاسخ صوتی ناموفق بود." } }
                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        if (utteranceId?.endsWith("-final") == true && voiceSessionActive && !busy) {
                            status.text = "گوش می‌دهم؛ برای پایان مکالمه «توقف» را بزن."; voicePanel?.setStatus("پاسخ تمام شد؛ دوباره گوش می‌دهم.")
                            startSpeech()
                        }
                    }
                }
            })
            val voices = tts?.voices.orEmpty().toList()
            val prefs = getSharedPreferences("winner_voice", MODE_PRIVATE)
            val savedVoice = prefs.getString("voice_name", null)
            val selected = voices.firstOrNull { it.name == savedVoice }
                ?: voices.firstOrNull { it.locale.language == "fa" }
                ?: tts?.defaultVoice
            val languageResult = if (selected != null) {
                tts?.voice = selected
                tts?.setLanguage(selected.locale)
            } else tts?.setLanguage(Locale("fa", "IR"))
            if (selected != null && selected.locale.language != "fa") {
                statusOrNull("صدای فارسی در موتور فعلی موجود نیست؛ صدای جایگزین فعال است.")
            }
            if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                val fallback = tts?.defaultVoice
                if (fallback != null) { tts?.voice = fallback; tts?.setLanguage(fallback.locale) }
                statusOrNull("صدای فارسی در موتور فعلی پشتیبانی نمی‌شود؛ صدای جایگزین فعال است. از بخش انتخاب موتور و صدا می‌توانی موتور دیگری نصب کنی.")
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
            showVoiceAssistant()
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
        voicePanel?.dismiss()
        speech?.destroy()
        tts?.stop()
        tts?.shutdown()
        worker.shutdownNow()
        super.onDestroy()
    }
}


private class WinnerOrbView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private fun d(v: Float) = v * density
    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f; val cy = height / 2f; val r = minOf(width, height) * 0.39f
        paint.style = android.graphics.Paint.Style.FILL
        paint.shader = android.graphics.RadialGradient(cx, cy, r * 1.8f,
            intArrayOf(Color.argb(95, 255, 42, 87), Color.argb(22, 111, 48, 130), Color.TRANSPARENT), null, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * 1.8f, paint)
        paint.shader = null; paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = d(1.2f)
        paint.color = Color.argb(120, 255, 119, 147); canvas.drawCircle(cx, cy, r * 1.18f, paint)
        paint.color = Color.argb(65, 113, 179, 255); canvas.drawCircle(cx, cy, r * 1.32f, paint)
        paint.style = android.graphics.Paint.Style.FILL
        paint.shader = android.graphics.RadialGradient(cx - r * .34f, cy - r * .42f, r * 1.55f,
            intArrayOf(Color.rgb(255, 174, 190), Color.rgb(244, 47, 91), Color.rgb(99, 18, 55), Color.rgb(18, 22, 42)),
            floatArrayOf(0f, .28f, .7f, 1f), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, paint); paint.shader = null
        paint.color = Color.argb(90, 255, 255, 255)
        canvas.drawOval(cx - r * .56f, cy - r * .72f, cx + r * .12f, cy - r * .48f, paint)
        paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = d(2.2f)
        paint.color = Color.argb(190, 255, 213, 224)
        canvas.drawArc(cx - r * .72f, cy - r * .72f, cx + r * .72f, cy + r * .72f, 205f, 105f, false, paint)
        paint.style = android.graphics.Paint.Style.FILL; paint.color = Color.WHITE
        canvas.drawCircle(cx, cy, d(3.2f), paint)
    }
}

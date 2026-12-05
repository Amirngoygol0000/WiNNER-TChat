package com.winner.tchat

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private lateinit var vault: DeviceIdentityStore
    private lateinit var serverInput: EditText
    private lateinit var inviteInput: EditText
    private lateinit var roomNameInput: EditText
    private lateinit var roomIdInput: EditText
    private lateinit var status: TextView
    private lateinit var enrollButton: Button
    private lateinit var createRoomButton: Button
    private lateinit var joinInviteButton: Button
    private lateinit var openChatButton: Button
    private lateinit var voiceButton: Button
    private lateinit var voiceNetworkMode: Spinner
    private lateinit var muteButton: Button
    private lateinit var leaveButton: Button
    private var voiceSession: VoiceRoomSession? = null
    private var micEnabled = true
    @Volatile private var activeBaseUrl: String? = null

    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) connectVoice() else status.text = "برای تماس صوتی باید اجازهٔ میکروفون را بدهی."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vault = DeviceIdentityStore(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 28)
            setBackgroundColor(android.graphics.Color.rgb(17, 17, 17))
        }
        fun field(hintText: String) = EditText(this).apply {
            hint = hintText
            setSingleLine(true)
            setTextColor(android.graphics.Color.WHITE)
            setHintTextColor(android.graphics.Color.LTGRAY)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        val title = TextView(this).apply {
            text = "WiNNER TChat"
            textSize = 26f
            setTextColor(android.graphics.Color.WHITE)
        }
        val note = TextView(this).apply {
            text = "بدون شماره و ایمیل؛ هویت دستگاه روی همین گوشی ساخته و رمزگذاری می‌شود."
            textSize = 14f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, 10, 0, 14)
        }
        serverInput = field("آدرس HTTPS سرور")
        inviteInput = field("کد دعوت ۸ حرفی برای ورود")
        roomNameInput = field("نام اتاق جدید")
        roomIdInput = field("شناسه اتاق (پس از ساخت/ورود پر می‌شود)")
        status = TextView(this).apply {
            text = if (runCatching { vault.load()?.accessToken?.isNotBlank() == true }.getOrDefault(false)) "هویت این دستگاه ذخیره شده است." else "برای شروع، دستگاه را فعال کن."
            setTextColor(android.graphics.Color.WHITE)
            setPadding(0, 14, 0, 14)
        }
        enrollButton = Button(this).apply {
            text = "فعال‌سازی خودکار دستگاه"
            setOnClickListener { runTask("در حال ساخت هویت دستگاه…") { ensureDevice(); "دستگاه آماده است؛ حالا اتاق بساز یا کد دعوت را وارد کن." } }
        }
        createRoomButton = Button(this).apply { text = "ساخت اتاق و کد دعوت"; setOnClickListener { createRoom() } }
        joinInviteButton = Button(this).apply { text = "ورود با کد دعوت"; setOnClickListener { joinInvite() } }
        openChatButton = Button(this).apply { text = "بازکردن چت متنی"; setOnClickListener { openChat() } }
        voiceNetworkMode = Spinner(this).apply {
            adapter = ArrayAdapter<String>(this@MainActivity, android.R.layout.simple_spinner_item, listOf("اتصال خودکار (UDP + TCP + TURN)", "آزمایش Relay (نیازمند TURN)"))
                .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(0)
        }
        voiceButton = Button(this).apply { text = "شروع تماس صوتی"; setOnClickListener { requestMicAndConnect() } }
        muteButton = Button(this).apply { text = "قطع میکروفون"; isEnabled = false; setOnClickListener { toggleMicrophone() } }
        leaveButton = Button(this).apply { text = "خروج از تماس"; isEnabled = false; setOnClickListener { leaveVoice() } }
        listOf(title, note, serverInput, enrollButton, roomNameInput, createRoomButton, inviteInput, joinInviteButton, roomIdInput, openChatButton, status, voiceNetworkMode, voiceButton, muteButton, leaveButton).forEach { root.addView(it) }
        setContentView(root)
    }

    private fun baseUrl(): String {
        val value = serverInput.text.toString().trim().trimEnd('/')
        require(value.startsWith("https://")) { "آدرس سرور باید HTTPS باشد." }
        return value
    }

    private fun api(path: String, method: String = "GET", body: JSONObject? = null, authenticated: Boolean = true): JSONObject {
        val endpoint = activeBaseUrl ?: error("آدرس سرور تنظیم نشده است.")
        val builder = Request.Builder().url(endpoint + path)
        if (method == "POST") builder.post((body ?: JSONObject()).toString().toRequestBody(jsonType)) else builder.get()
        if (authenticated) {
            val token = vault.load()?.accessToken.orEmpty()
            require(token.isNotBlank()) { "ابتدا دستگاه را فعال کن." }
            builder.header("Authorization", "Bearer " + token)
        }
        http.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching { JSONObject(raw).optString("detail") }.getOrDefault(raw)
                error("خطای سرور " + response.code + ": " + detail)
            }
            return JSONObject(raw)
        }
    }

    private suspend fun ensureDevice(): DeviceIdentity {
        val existing = vault.load()
        if (existing != null && existing.accessToken.isNotBlank()) return existing
        val keys = existing ?: vault.createKeys()
        val body = JSONObject()
            .put("box_public_key", keys.boxPublic.joinToString("") { "%02x".format(it) })
            .put("signing_public_key", keys.signingPublic.joinToString("") { "%02x".format(it) })
        val result = withContext(Dispatchers.IO) { api("/v1/devices", "POST", body, authenticated = false) }
        val saved = keys.copy(accessToken = result.getString("access_token"))
        vault.save(saved)
        return saved
    }

    private fun runTask(progress: String, task: suspend () -> String) {
        val endpoint = try { baseUrl() } catch (e: Exception) {
            status.text = e.message ?: "آدرس سرور نامعتبر است."
            return
        }
        activeBaseUrl = endpoint
        status.text = progress
        setBusy(true)
        lifecycleScope.launch {
            try { status.text = task() }
            catch (e: Exception) { status.text = e.message ?: "عملیات ناموفق بود." }
            finally { setBusy(false) }
        }
    }

    private fun setBusy(busy: Boolean) {
        enrollButton.isEnabled = !busy
        createRoomButton.isEnabled = !busy
        joinInviteButton.isEnabled = !busy
        openChatButton.isEnabled = !busy
        voiceButton.isEnabled = !busy && voiceSession == null
    }

    private fun createRoom() = runTask("در حال ساخت اتاق…") {
        ensureDevice()
        val name = roomNameInput.text.toString().trim().ifBlank { "اتاق WiNNER" }
        val result = withContext(Dispatchers.IO) { api("/v1/rooms", "POST", JSONObject().put("name", name)) }
        roomIdInput.setText(result.getString("room_id"))
        val code = result.getString("invite_code")
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("WiNNER invite", code))
        "اتاق ساخته شد. کد دعوت " + code + " (در کلیپ‌بورد کپی شد). کد ۱۰ دقیقه اعتبار دارد."
    }

    private fun joinInvite() = runTask("در حال بررسی کد دعوت…") {
        ensureDevice()
        val code = inviteInput.text.toString().trim().uppercase()
        require(code.matches(Regex("[A-HJ-NP-Z2-9]{8}"))) { "کد دعوت باید ۸ حرف/عدد معتبر باشد." }
        val result = withContext(Dispatchers.IO) { api("/v1/invites/accept", "POST", JSONObject().put("code", code)) }
        roomIdInput.setText(result.getString("room_id"))
        "با موفقیت وارد اتاق شدی. حالا می‌توانی چت متنی یا تماس صوتی را شروع کنی."
    }

    private fun openChat() {
        try {
            val roomId = roomIdInput.text.toString().trim()
            require(roomId.isNotBlank()) { "اول اتاق بساز یا با کد دعوت وارد شو." }
            startActivity(
                Intent(this, ChatActivity::class.java)
                    .putExtra(ChatActivity.EXTRA_SERVER_URL, baseUrl())
                    .putExtra(ChatActivity.EXTRA_ROOM_ID, roomId)
            )
        } catch (e: Exception) {
            status.text = e.message ?: "بازکردن چت ناموفق بود."
        }
    }

    private fun requestMicAndConnect() {
        if (roomIdInput.text.toString().trim().isBlank()) { status.text = "اول اتاق بساز یا با کد دعوت وارد شو."; return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) connectVoice()
        else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun connectVoice() {
        runTask("در حال اتصال به تماس صوتی…") {
            ensureDevice()
            val roomId = roomIdInput.text.toString().trim()
            val credentials = withContext(Dispatchers.IO) { api("/v1/rooms/" + roomId + "/voice-token", "POST") }
            val session = VoiceRoomSession(this@MainActivity)
            val relayOnly = voiceNetworkMode.selectedItemPosition == 1
            val usedRelay = session.connect(credentials.getString("server_url"), credentials.getString("participant_token"), relayOnly)
            voiceSession = session
            micEnabled = true
            muteButton.isEnabled = true
            leaveButton.isEnabled = true
            if (usedRelay) "تماس از مسیر Relay برقرار شد؛ کیفیت به سرور TURN بستگی دارد."
            else "تماس با مسیر ICE خودکار برقرار شد."
        }
    }

    private fun toggleMicrophone() {
        val session = voiceSession ?: return
        val next = !micEnabled
        lifecycleScope.launch {
            try {
                session.setMicrophoneEnabled(next)
                micEnabled = next
                muteButton.text = if (micEnabled) "قطع میکروفون" else "فعال‌کردن میکروفون"
            } catch (_: Exception) { status.text = "تغییر وضعیت میکروفون ناموفق بود." }
        }
    }

    private fun leaveVoice() {
        val session = voiceSession ?: return
        lifecycleScope.launch {
            runCatching { session.disconnect() }
            voiceSession = null
            micEnabled = true
            muteButton.isEnabled = false
            leaveButton.isEnabled = false
            muteButton.text = "قطع میکروفون"
            voiceButton.isEnabled = true
            status.text = "از تماس خارج شدی."
        }
    }

    override fun onDestroy() {
        voiceSession?.let { session -> lifecycleScope.launch { runCatching { session.disconnect() } } }
        voiceSession = null
        super.onDestroy()
    }
}

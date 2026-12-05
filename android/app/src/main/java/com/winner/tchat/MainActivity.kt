package com.winner.tchat

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private val http = OkHttpClient()
    private lateinit var serverInput: EditText
    private lateinit var accessTokenInput: EditText
    private lateinit var roomIdInput: EditText
    private lateinit var status: TextView
    private lateinit var joinButton: Button
    private lateinit var muteButton: Button
    private lateinit var leaveButton: Button
    private var voiceSession: VoiceRoomSession? = null
    private var micEnabled = true

    private val microphonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) connectVoice() else status.text = "برای تماس صوتی باید اجازهٔ میکروفون را بدهی."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 56, 40, 32)
            setBackgroundColor(android.graphics.Color.rgb(17, 17, 17))
        }
        fun field(hintText: String, secret: Boolean = false) = EditText(this).apply {
            hint = hintText
            setSingleLine(true)
            setTextColor(android.graphics.Color.WHITE)
            setHintTextColor(android.graphics.Color.LTGRAY)
            if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 12 }
        }
        val title = TextView(this).apply {
            text = "WiNNER TChat · Voice"
            textSize = 26f
            setTextColor(android.graphics.Color.WHITE)
        }
        val note = TextView(this).apply {
            text = "نسخهٔ توسعه: آدرس HTTPS سرور، توکن دستگاه و شناسهٔ اتاق لازم است."
            textSize = 14f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, 12, 0, 18)
        }
        serverInput = field("آدرس HTTPS سرور")
        accessTokenInput = field("توکن دستگاه (Bearer)", true)
        roomIdInput = field("شناسهٔ اتاق")
        status = TextView(this).apply {
            text = "هنوز به اتاق صوتی متصل نیستی."
            setTextColor(android.graphics.Color.WHITE)
            setPadding(0, 18, 0, 18)
        }
        joinButton = Button(this).apply {
            text = "پیوستن به تماس"
            setOnClickListener { requestMicAndConnect() }
        }
        muteButton = Button(this).apply {
            text = "قطع میکروفون"
            isEnabled = false
            setOnClickListener { toggleMicrophone() }
        }
        leaveButton = Button(this).apply {
            text = "خروج از تماس"
            isEnabled = false
            setOnClickListener { leaveVoice() }
        }
        root.addView(title)
        root.addView(note)
        root.addView(serverInput)
        root.addView(accessTokenInput)
        root.addView(roomIdInput)
        root.addView(status)
        root.addView(joinButton)
        root.addView(muteButton)
        root.addView(leaveButton)
        setContentView(root)
    }

    private fun requestMicAndConnect() {
        val server = serverInput.text.toString().trim().trimEnd('/')
        val token = accessTokenInput.text.toString().trim()
        val room = roomIdInput.text.toString().trim()
        if (!server.startsWith("https://") || token.isBlank() || room.isBlank()) {
            status.text = "آدرس HTTPS، توکن دستگاه و شناسهٔ اتاق را کامل وارد کن."
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED) connectVoice()
        else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun connectVoice() {
        val server = serverInput.text.toString().trim().trimEnd('/')
        val bearer = accessTokenInput.text.toString().trim()
        val roomId = roomIdInput.text.toString().trim()
        joinButton.isEnabled = false
        status.text = "در حال دریافت مجوز تماس و اتصال…"
        lifecycleScope.launch {
            try {
                val credentials = withContext(Dispatchers.IO) {
                    val request = Request.Builder()
                        .url("$server/v1/rooms/$roomId/voice-token")
                        .post(ByteArray(0).toRequestBody(null))
                        .header("Authorization", "Bearer $bearer")
                        .build()
                    http.newCall(request).execute().use { response ->
                        val body = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault(body)
                            error("سرور ${response.code}: $detail")
                        }
                        JSONObject(body)
                    }
                }
                val session = VoiceRoomSession(this@MainActivity)
                session.connect(credentials.getString("server_url"), credentials.getString("participant_token"))
                voiceSession = session
                status.text = "به تماس صوتی متصل شدی."
                muteButton.isEnabled = true
                leaveButton.isEnabled = true
            } catch (e: Exception) {
                status.text = "اتصال ناموفق بود: ${e.message ?: "خطای نامشخص"}"
                joinButton.isEnabled = true
            }
        }
    }

    private fun toggleMicrophone() {
        val session = voiceSession ?: return
        micEnabled = !micEnabled
        lifecycleScope.launch {
            try {
                session.setMicrophoneEnabled(micEnabled)
                muteButton.text = if (micEnabled) "قطع میکروفون" else "فعال‌کردن میکروفون"
            } catch (e: Exception) {
                micEnabled = !micEnabled
                status.text = "تغییر وضعیت میکروفون ناموفق بود."
            }
        }
    }

    private fun leaveVoice() {
        val session = voiceSession ?: return
        lifecycleScope.launch {
            runCatching { session.disconnect() }
            voiceSession = null
            micEnabled = true
            status.text = "از تماس خارج شدی."
            muteButton.isEnabled = false
            leaveButton.isEnabled = false
            joinButton.isEnabled = true
            muteButton.text = "قطع میکروفون"
        }
    }

    override fun onDestroy() {
        voiceSession?.let { session -> lifecycleScope.launch { runCatching { session.disconnect() } } }
        voiceSession = null
        super.onDestroy()
    }
}

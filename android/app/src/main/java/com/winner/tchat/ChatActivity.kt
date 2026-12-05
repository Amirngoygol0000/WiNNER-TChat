package com.winner.tchat

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.goterl.lazysodium.interfaces.Box
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ChatActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_SERVER_URL = "server_url"
        const val EXTRA_ROOM_ID = "room_id"
    }

    private data class Peer(val deviceId: String, val boxPublic: ByteArray, val signingPublic: ByteArray)

    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()
    private lateinit var identity: DeviceIdentity
    private lateinit var serverUrl: String
    private lateinit var roomId: String
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var composer: EditText
    private lateinit var sendButton: Button
    private val crypto = ChatCrypto()
    private var socket: WebSocket? = null
    @Volatile private var connected = false
    @Volatile private var destroyed = false
    @Volatile private var reconnectScheduled = false
    private var reconnectAttempts = 0
    private val reconnectHandler = Handler(Looper.getMainLooper())
    private val reconnectTask = Runnable {
        reconnectScheduled = false
        if (!destroyed && !connected) connectSocket()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        serverUrl = intent.getStringExtra(EXTRA_SERVER_URL).orEmpty().trimEnd('/')
        roomId = intent.getStringExtra(EXTRA_ROOM_ID).orEmpty()
        val savedIdentity = DeviceIdentityStore(this).load()
        if (savedIdentity == null || !serverUrl.startsWith("https://") || roomId.isBlank()) {
            finish()
            return
        }
        identity = savedIdentity

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 18)
            setBackgroundColor(android.graphics.Color.rgb(17, 17, 17))
        }
        val title = TextView(this).apply {
            text = "WiNNER TChat 🇮🇷 • اتاق " + roomId.take(8)
            textSize = 20f
            setTextColor(android.graphics.Color.WHITE)
        }
        status = TextView(this).apply {
            text = "در حال اتصال…"
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, 8, 0, 12)
        }
        transcript = TextView(this).apply {
            text = "پیام‌ها در این نسخه فقط هنگام آنلاین‌بودن اعضا منتقل می‌شوند؛ تاریخچهٔ دائمی هنوز فعال نیست."
            textSize = 15f
            setTextColor(android.graphics.Color.WHITE)
            setPadding(10, 10, 10, 10)
        }
        val scroll = ScrollView(this).apply {
            addView(transcript)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setBackgroundColor(android.graphics.Color.rgb(28, 28, 28))
        }
        composer = EditText(this).apply {
            hint = "پیامت را بنویس…"
            setTextColor(android.graphics.Color.WHITE)
            setHintTextColor(android.graphics.Color.LTGRAY)
            setSingleLine(false)
        }
        sendButton = Button(this).apply {
            text = "ارسال پیام 💬"
            isEnabled = false
            setOnClickListener { sendMessage() }
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(composer, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(sendButton)
        }

        val stickerTitle = TextView(this).apply {
            text = "استیکرهای سریع 🇮🇷"
            textSize = 14f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, 10, 0, 4)
        }
        val stickerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        listOf("👋", "❤️", "😂", "🔥", "🎮", "🏆", "🚀", "🌟", "😎", "🤝", "🎧", "🎉", "👍", "🇮🇷").forEach { sticker ->
            stickerRow.addView(Button(this).apply {
                text = sticker
                contentDescription = "افزودن استیکر $sticker"
                minWidth = 0
                setPadding(10, 0, 10, 0)
                setOnClickListener {
                    val start = composer.selectionStart.coerceAtLeast(0).coerceAtMost(composer.text.length)
                    val end = composer.selectionEnd.coerceAtLeast(0).coerceAtMost(composer.text.length)
                    val insertAt = minOf(start, end)
                    composer.text.replace(insertAt, maxOf(start, end), sticker)
                    composer.setSelection(insertAt + sticker.length)
                }
            })
        }
        val stickerScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(stickerRow)
        }

        root.addView(title)
        root.addView(status)
        root.addView(scroll)
        root.addView(stickerTitle)
        root.addView(stickerScroll)
        root.addView(bottom)
        setContentView(root)

        connectSocket()
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { refreshPeers() }
            } catch (e: Exception) {
                appendLine("دریافت اعضای اتاق ناموفق بود: " + (e.message ?: "خطای نامشخص"))
            }
        }
    }

    private fun wsUrl(): String = "wss://" + serverUrl.removePrefix("https://") + "/v1/ws"

    private fun connectSocket() {
        socket = http.newWebSocket(Request.Builder().url(wsUrl()).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("token", identity.accessToken).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val packet = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (packet.optString("type")) {
                    "connected" -> runOnUiThread {
                        connected = true
                        reconnectAttempts = 0
                        reconnectScheduled = false
                        reconnectHandler.removeCallbacks(reconnectTask)
                        sendButton.isEnabled = true
                        status.text = "متصل شدی؛ پیام‌ها برای اعضای آنلاین ارسال می‌شوند."
                    }
                    "sent" -> runOnUiThread {
                        status.text = "پیام به " + packet.optInt("delivered") + " عضو آنلاین تحویل شد."
                    }
                    "message" -> receiveMessage(packet)
                    "error" -> runOnUiThread { status.text = "خطای سرور: " + packet.optString("detail") }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected = false
                if (socket === webSocket) socket = null
                scheduleReconnect("اتصال قطع شد: " + (t.message ?: "خطای شبکه"))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected = false
                if (socket === webSocket) socket = null
                if (!destroyed && code != 1000) {
                    scheduleReconnect("اتصال بسته شد: " + reason.ifBlank { code.toString() })
                } else {
                    runOnUiThread {
                        sendButton.isEnabled = false
                        status.text = "اتصال بسته شد."
                    }
                }
            }
        })
    }

    private fun scheduleReconnect(reason: String) {
        if (destroyed || reconnectScheduled) return
        reconnectScheduled = true
        val delayMs = minOf(30_000L, 1_000L shl reconnectAttempts.coerceAtMost(5))
        reconnectAttempts = (reconnectAttempts + 1).coerceAtMost(6)
        runOnUiThread {
            sendButton.isEnabled = false
            status.text = reason + "؛ تلاش مجدد تا " + (delayMs / 1000) + " ثانیهٔ دیگر…"
            reconnectHandler.postDelayed(reconnectTask, delayMs)
        }
    }

    private fun sendMessage() {
        val message = composer.text.toString()
        if (message.isBlank()) return
        if (!connected) {
            status.text = "هنوز به سرور وصل نیستی."
            return
        }
        sendButton.isEnabled = false
        lifecycleScope.launch {
            try {
                val members = withContext(Dispatchers.IO) { refreshPeers() }
                val ownPublic = identity.boxPublic.toHex()
                val recipients = members.values.filter { it.boxPublic.toHex() != ownPublic }
                require(recipients.isNotEmpty()) { "هنوز عضو دیگری در اتاق نیست." }
                val envelopes = JSONObject()
                for (peer in recipients) {
                    val encrypted = withContext(Dispatchers.Default) {
                        crypto.encryptForPeer(roomId, message, identity, peer.boxPublic)
                    }
                    envelopes.put(peer.deviceId, JSONObject().put("ciphertext", encrypted.first).put("signature", encrypted.second))
                }
                val packet = JSONObject().put("type", "message").put("room_id", roomId).put("ciphertexts", envelopes)
                check(socket?.send(packet.toString()) == true) { "ارسال به سوکت ناموفق بود." }
                composer.setText("")
                appendLine("من: " + message)
            } catch (e: Exception) {
                appendLine("ارسال ناموفق بود: " + (e.message ?: "خطای نامشخص"))
            } finally {
                sendButton.isEnabled = connected
            }
        }
    }

    private fun receiveMessage(packet: JSONObject) {
        if (packet.optString("room_id") != roomId) return
        lifecycleScope.launch {
            try {
                val senderId = packet.getString("from_device_id")
                val peer = withContext(Dispatchers.IO) {
                    refreshPeers()[senderId] ?: error("فرستنده عضو این اتاق نیست.")
                }
                val claimedKey = packet.getString("sender_signing_public_key").lowercase()
                require(claimedKey == peer.signingPublic.toHex()) { "کلید امضای فرستنده با فهرست اعضا مطابقت ندارد." }
                val plaintext = withContext(Dispatchers.Default) {
                    crypto.decryptFromPeer(
                        roomId,
                        packet.getString("ciphertext"),
                        packet.getString("signature"),
                        peer.boxPublic,
                        peer.signingPublic,
                        identity
                    )
                }
                appendLine(senderId.take(8) + ": " + plaintext)
            } catch (e: Exception) {
                appendLine("پیام دریافت شد اما اعتبارسنجی/رمزگشایی ناموفق بود: " + (e.message ?: "خطای نامشخص"))
            }
        }
    }

    private fun refreshPeers(): Map<String, Peer> {
        val request = Request.Builder()
            .url(serverUrl + "/v1/rooms/" + roomId + "/members")
            .header("Authorization", "Bearer " + identity.accessToken)
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "خطای دریافت اعضا " + response.code + ": " + raw }
            val rows = JSONObject(raw).getJSONArray("members")
            val updated = HashMap<String, Peer>()
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val peer = Peer(
                    row.getString("device_id"),
                    row.getString("box_public_key").hexToBytes(),
                    row.getString("signing_public_key").hexToBytes()
                )
                updated[peer.deviceId] = peer
            }
            return updated
        }
    }

    private fun appendLine(line: String) {
        runOnUiThread { transcript.append("\n\n" + line) }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray {
        require(length % 2 == 0)
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    override fun onDestroy() {
        destroyed = true
        connected = false
        reconnectHandler.removeCallbacks(reconnectTask)
        socket?.close(1000, "leaving chat")
        socket = null
        super.onDestroy()
    }
}

package com.winner.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class WakeWordService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var stopped = false
    private val channelId = "winner_ai_wakeword"

    override fun onCreate() { super.onCreate(); createChannel() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        stopped = false
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf(); return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        startListening()
        return START_STICKY
    }

    private fun startListening() {
        if (listening || stopped) return
        runCatching {
            recognizer?.destroy()
            recognizer = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            } else SpeechRecognizer.createSpeechRecognizer(this)
            recognizer = recognizer!!.apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { listening = true }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { listening = false }
                    override fun onError(error: Int) { listening = false; restartSoon() }
                    override fun onResults(results: Bundle?) {
                        listening = false
                        val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (phrase.contains("سلام وینر", ignoreCase = true) || phrase.contains("سلام winner", ignoreCase = true)) {
                            stopped=true
                            runCatching { recognizer?.cancel(); recognizer?.destroy() }
                            val open=Intent(this@WakeWordService,MainActivity::class.java)
                                .setAction("com.winner.ai.WAKE_TRIGGERED")
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            val pending=PendingIntent.getActivity(this@WakeWordService,12,open,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            val manager=getSystemService(NotificationManager::class.java)
                            manager.notify(NOTIFICATION_ID,notification("«سلام وینر» شنیده شد؛ برای بازکردن دستیار و گفتن فرمان، این اعلان را لمس کن.",pending))
                            // Keep the foreground notification visible, but stop microphone capture.
                            // Tapping it opens the Activity; its wake handler then stops this service.
                            return
                        }
                        restartSoon()
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer?.startListening(request)
        }.onFailure { stopSelf() }
    }

    private fun restartSoon() {
        android.os.Handler(mainLooper).postDelayed({ if (!stopped) startListening() }, 900)
    }

    private fun notification(message: String = "شنوندهٔ «سلام وینر» فعال است؛ تشخیص آفلاین در صورت پشتیبانی ترجیح داده می‌شود، اما موتور گفتار سیستم ممکن است از اینترنت استفاده کند.", content: PendingIntent? = null): Notification {
        val open = content ?: PendingIntent.getActivity(this, 11, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 13, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("WINNER AI • شنوندهٔ فعال‌سازی")
            .setContentText(message).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause), "توقف میکروفون", stop).build()).build()
        else Notification.Builder(this).setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("WINNER AI")
            .setContentText(message).setContentIntent(open).setOngoing(true).build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "فعال‌سازی صوتی WINNER AI", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        stopped = true
        recognizer?.cancel(); recognizer?.destroy(); recognizer = null; listening = false
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object { const val ACTION_STOP = "com.winner.ai.STOP_WAKEWORD"; private const val NOTIFICATION_ID = 7001 }
}

package com.winner.tchat

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 72, 48, 32)
            setBackgroundColor(android.graphics.Color.rgb(17, 17, 17))
        }

        val title = TextView(this).apply {
            text = "WiNNER TChat"
            textSize = 30f
            setTextColor(android.graphics.Color.WHITE)
        }
        val subtitle = TextView(this).apply {
            text = "Private conversations. No account required."
            textSize = 15f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, 12, 0, 32)
        }
        status = TextView(this).apply {
            text = "Your private identity will be created on this device."
            textSize = 15f
            setTextColor(android.graphics.Color.WHITE)
            setPadding(0, 12, 0, 24)
        }
        val unlock = Button(this).apply {
            text = "Unlock with biometrics"
            setOnClickListener { authenticate() }
        }
        val note = TextView(this).apply {
            text = "Biometric verification stays on your device. No fingerprint data is sent to the server."
            textSize = 13f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, 24, 0, 0)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(status)
        root.addView(unlock)
        root.addView(note)
        setContentView(root)
    }

    private fun authenticate() {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            status.text = "No supported device authentication is configured. Set a screen lock or biometrics first."
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    status.text = "Device authentication succeeded. Secure identity setup is the next development step."
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    status.text = "Authentication cancelled or unavailable."
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    status.text = "Authentication was not recognized. Try again."
                }
            })

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock WiNNER TChat")
            .setSubtitle("Verify locally on this device")
            .setAllowedAuthenticators(authenticators)
            .build()

        prompt.authenticate(info)
    }
}

package com.winner.tchat

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.json.JSONObject
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class DeviceIdentity(
    val boxPrivate: ByteArray,
    val boxPublic: ByteArray,
    val signingPrivate: ByteArray,
    val signingPublic: ByteArray,
    val accessToken: String
)

/** Stores device private keys and the bearer token encrypted with an Android Keystore AES key. */
class DeviceIdentityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("winner_identity", Context.MODE_PRIVATE)
    private val alias = "winner_tchat_identity_v1"

    private fun encryptionKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun load(): DeviceIdentity? {
        val blob = prefs.getString("identity", null) ?: return null
        val packed = Base64.decode(blob, Base64.NO_WRAP)
        require(packed.size > 12) { "Stored identity is damaged" }
        val iv = packed.copyOfRange(0, 12)
        val encrypted = packed.copyOfRange(12, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, encryptionKey(), GCMParameterSpec(128, iv))
        val json = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        return DeviceIdentity(
            Base64.decode(json.getString("box_private"), Base64.NO_WRAP),
            Base64.decode(json.getString("box_public"), Base64.NO_WRAP),
            Base64.decode(json.getString("signing_private"), Base64.NO_WRAP),
            Base64.decode(json.getString("signing_public"), Base64.NO_WRAP),
            json.optString("access_token")
        )
    }

    fun save(identity: DeviceIdentity) {
        val json = JSONObject()
            .put("box_private", Base64.encodeToString(identity.boxPrivate, Base64.NO_WRAP))
            .put("box_public", Base64.encodeToString(identity.boxPublic, Base64.NO_WRAP))
            .put("signing_private", Base64.encodeToString(identity.signingPrivate, Base64.NO_WRAP))
            .put("signing_public", Base64.encodeToString(identity.signingPublic, Base64.NO_WRAP))
            .put("access_token", identity.accessToken)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, encryptionKey())
        val encrypted = cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        check(prefs.edit().putString("identity", Base64.encodeToString(packed, Base64.NO_WRAP)).commit())
    }

    fun createKeys(): DeviceIdentity {
        val random = SecureRandom()
        val box = X25519PrivateKeyParameters(random)
        val signing = Ed25519PrivateKeyParameters(random)
        return DeviceIdentity(
            box.encoded, box.generatePublicKey().encoded,
            signing.encoded, signing.generatePublicKey().encoded, ""
        )
    }
}

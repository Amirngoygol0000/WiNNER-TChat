package com.winner.tchat

import com.goterl.lazysodium.LazySodiumAndroid
import com.goterl.lazysodium.SodiumAndroid
import com.goterl.lazysodium.interfaces.Box
import com.goterl.lazysodium.interfaces.Sign
import com.goterl.lazysodium.utils.Key
import com.goterl.lazysodium.utils.KeyPair
import java.nio.charset.StandardCharsets

/**
 * Wire-compatible with the existing PyNaCl Box + Ed25519 client.
 * Uses the project's existing static device keys; this is not a Signal-style ratchet.
 */
class ChatCrypto {
    private val sodium = LazySodiumAndroid(SodiumAndroid(), StandardCharsets.UTF_8)
    private val box = sodium as Box.Lazy
    private val sign = sodium as Sign.Lazy

    fun encryptForPeer(roomId: String, plaintext: String, identity: DeviceIdentity, peerBoxPublic: ByteArray): Pair<String, String> {
        require(identity.boxPrivate.size == 32 && peerBoxPublic.size == 32)
        require(identity.signingPrivate.size == 32 && identity.signingPublic.size == 32)
        val nonce = sodium.randomBytesBuf(Box.NONCEBYTES)
        val pair = KeyPair(Key.fromBytes(peerBoxPublic), Key.fromBytes(identity.boxPrivate))
        val encryptedHex = box.cryptoBoxEasy(plaintext, nonce, pair).lowercase()
        val ciphertextHex = sodium.sodiumBin2Hex(nonce).lowercase() + encryptedHex
        val secret = identity.signingPrivate + identity.signingPublic
        val signature = sign.cryptoSignDetached(roomId + ":" + ciphertextHex, Key.fromBytes(secret)).lowercase()
        return ciphertextHex to signature
    }

    fun decryptFromPeer(
        roomId: String,
        ciphertextHex: String,
        signatureHex: String,
        senderBoxPublic: ByteArray,
        senderSigningPublic: ByteArray,
        identity: DeviceIdentity
    ): String {
        val normalized = ciphertextHex.lowercase()
        require(normalized.length >= (Box.NONCEBYTES + Box.MACBYTES) * 2 && normalized.length % 2 == 0)
        require(senderBoxPublic.size == 32 && senderSigningPublic.size == 32)
        check(sign.cryptoSignVerifyDetached(signatureHex, roomId + ":" + normalized, Key.fromBytes(senderSigningPublic))) {
            "امضای پیام معتبر نیست."
        }
        val nonceLength = Box.NONCEBYTES * 2
        val nonce = normalized.substring(0, nonceLength).hexToBytes()
        val encrypted = normalized.substring(nonceLength)
        val pair = KeyPair(Key.fromBytes(senderBoxPublic), Key.fromBytes(identity.boxPrivate))
        return box.cryptoBoxOpenEasy(encrypted, nonce, pair)
    }

    private fun String.hexToBytes(): ByteArray {
        require(length % 2 == 0)
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}

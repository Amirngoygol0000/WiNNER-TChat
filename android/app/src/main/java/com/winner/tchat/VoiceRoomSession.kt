package com.winner.tchat

import android.content.Context
import io.livekit.android.ConnectOptions
import io.livekit.android.LiveKit
import io.livekit.android.room.Room
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import livekit.org.webrtc.PeerConnection

/**
 * LiveKit audio session with two network policies:
 * - automatic: allow UDP and TCP ICE candidates; WebRTC chooses the viable route.
 * - relay-only: diagnostic mode that requires TURN to be configured by the media server.
 * Relay-only does not guarantee TURN/TLS specifically; the server's ICE configuration
 * determines which relay transports are available.
 */
class VoiceRoomSession(context: Context) {
    private val appContext = context.applicationContext
    private var room: Room = LiveKit.create(appContext)

    /** Returns true if the connection was established in relay-only mode. */
    suspend fun connect(serverUrl: String, participantToken: String, relayOnly: Boolean = false): Boolean {
        require(serverUrl.startsWith("wss://") || serverUrl.startsWith("ws://")) {
            "LiveKit URL must use ws:// or wss://"
        }
        require(participantToken.isNotBlank()) { "LiveKit participant token is required" }

        if (relayOnly) {
            try {
                connectWithPolicy(serverUrl, participantToken, relay = true)
                return true
            } catch (error: Exception) {
                resetRoomSafely()
                throw error
            }
        }

        try {
            connectWithPolicy(serverUrl, participantToken, relay = false)
            return false
        } catch (automaticError: Exception) {
            // Cancellation must not start a second network attempt, but the partially
            // initialized peer connection still needs to be released safely.
            resetRoomSafely()
            if (automaticError is CancellationException) throw automaticError
            try {
                connectWithPolicy(serverUrl, participantToken, relay = true)
                return true
            } catch (relayError: Exception) {
                resetRoomSafely()
                relayError.addSuppressed(automaticError)
                throw relayError
            }
        }
    }

    private suspend fun resetRoomSafely() {
        withContext(NonCancellable) {
            runCatching { room.disconnect() }
            room = LiveKit.create(appContext)
        }
    }

    private suspend fun connectWithPolicy(serverUrl: String, participantToken: String, relay: Boolean) {
        val rtcConfig = PeerConnection.RTCConfiguration(emptyList()).apply {
            iceTransportsType = if (relay) {
                PeerConnection.IceTransportsType.RELAY
            } else {
                PeerConnection.IceTransportsType.ALL
            }
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
        }
        room.connect(serverUrl, participantToken, ConnectOptions(rtcConfig = rtcConfig))
        room.localParticipant.setMicrophoneEnabled(true)
    }

    suspend fun setMicrophoneEnabled(enabled: Boolean) {
        room.localParticipant.setMicrophoneEnabled(enabled)
    }

    suspend fun disconnect() {
        room.disconnect()
    }
}

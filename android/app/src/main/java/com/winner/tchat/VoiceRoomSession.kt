package com.winner.tchat

import android.content.Context
import io.livekit.android.LiveKit
import io.livekit.android.room.Room

/**
 * Thin LiveKit audio-room wrapper.
 * The caller must obtain RECORD_AUDIO permission before calling connect().
 * The LiveKit participant token must come from the WiNNER TChat backend;
 * never place API secrets in this Android app.
 */
class VoiceRoomSession(context: Context) {
    private val room: Room = LiveKit.create(context.applicationContext)

    suspend fun connect(serverUrl: String, participantToken: String) {
        require(serverUrl.startsWith("wss://") || serverUrl.startsWith("ws://")) {
            "LiveKit URL must use ws:// or wss://"
        }
        require(participantToken.isNotBlank()) { "LiveKit participant token is required" }
        room.connect(serverUrl, participantToken)
        room.localParticipant.setMicrophoneEnabled(true)
    }

    suspend fun setMicrophoneEnabled(enabled: Boolean) {
        room.localParticipant.setMicrophoneEnabled(enabled)
    }

    suspend fun disconnect() {
        room.disconnect()
    }
}

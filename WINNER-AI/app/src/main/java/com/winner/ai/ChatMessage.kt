package com.winner.ai

internal data class ChatMessage(
    val role: String,
    val content: String,
    val time: Long = System.currentTimeMillis()
)

package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage

/**
 * Snapshot of the conversation context used for local telemetry estimation.
 */
data class ConversationTelemetryContext(
    val history: List<ChatMessage>,
    val systemPrompt: String,
)

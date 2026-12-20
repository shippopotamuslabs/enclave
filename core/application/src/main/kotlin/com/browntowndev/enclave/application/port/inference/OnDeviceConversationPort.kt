package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import kotlinx.coroutines.flow.Flow

/**
 * A single on-device LLM conversation session.
 *
 * Implementations wrap a native conversation runtime (the LiteRT-LM
 * realization lives in `:core:infrastructure:inference`). Callers depend
 * only on this port: sending messages, cancelling the in-flight
 * generation, and reading benchmark metrics from the most recent turn.
 */
interface OnDeviceConversationPort {
    /**
     * Sends a message to the LLM and returns a flow of response segments.
     * @param message The message to send to the LLM.
     * @param options Per-request generation options (e.g., reasoning budget).
     * @return A flow emitting response segments from the streaming response.
     */
    fun sendMessageAsync(
        message: String,
        options: GenerationOptions? = null,
    ): Flow<ConversationResponse>

    /**
     * Cancels the current ongoing generation on the native conversation.
     * This signals the native engine to stop producing tokens immediately.
     * The active [sendMessageAsync] flow will receive a CancellationException via
     * its completion callback, which the caller should handle gracefully.
     */
    fun cancelProcess()

    /**
     * Returns benchmark metrics from the most recent completed turn, if available.
     */
    fun benchmarkInfo(): ConversationBenchmarkSnapshot?
}

/**
 * Benchmark snapshot of the most recent completed turn, for telemetry.
 */
data class ConversationBenchmarkSnapshot(
    val initTimeInSecond: Double,
    val timeToFirstTokenInSecond: Double,
    val lastPrefillTokenCount: Int,
    val lastDecodeTokenCount: Int,
    val lastPrefillTokensPerSecond: Double,
    val lastDecodeTokensPerSecond: Double,
)

/**
 * Represents a streaming response segment, which can contain user-facing text,
 * hidden reasoning (thought), or both.
 */
data class ConversationResponse(
    val text: String = "",
    val thought: String = "",
)

package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.inference.AgentLoopToolCallFormat
import com.browntowndev.enclave.domain.model.inference.ToolStreamGateHandle
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort

/**
 * Per-model-turn streaming gate over [ToolStreamGatePort] (centralized-leaked-tool-call-recovery).
 */
internal class ModelTurnStreamGate(
    private val port: ToolStreamGatePort,
    private val allowToolCall: Boolean,
    private val toolCallFormat: AgentLoopToolCallFormat = AgentLoopToolCallFormat.XML_TOOL_CALL,
) {
    private var handle: ToolStreamGateHandle = port.create(allowToolCall, toolCallFormat)
    private var finishedBufferText: String = ""

    suspend fun onProviderTextChunk(
        chunk: String,
        emit: suspend (String) -> Unit,
    ) {
        val push = port.push(handle, chunk)
        if (push.emittedPrefix.isNotEmpty()) {
            emit(push.emittedPrefix)
        }
    }

    /**
     * ENC-1239 (F1): emit any gate-held plain text before a mid-turn lifecycle
     * signal (e.g. a steered slice's answer-stream boundary) enqueues, so the
     * signal never lands ahead of text the slice already produced. Held tool
     * markup stays suppressed (the finish takes the native-tool-turn path when
     * markup is present, exactly like [finish]). The current gate is finished
     * and replaced with a fresh one for the resumed slice; its buffer is
     * retained so [bufferedText] still returns the whole turn for engine
     * ingest. Safe-prefix text already emitted during the turn is unaffected.
     */
    suspend fun flushHeldText(emit: suspend (String) -> Unit) {
        val finish = port.finish(handle, port.hasToolMarkup(handle))
        if (finish.trailingFlush.isNotEmpty()) {
            emit(finish.trailingFlush)
        }
        finishedBufferText += port.bufferedText(handle)
        handle = port.create(allowToolCall, toolCallFormat)
    }

    suspend fun finish(
        hasNativeToolCalls: Boolean,
        emit: suspend (String) -> Unit = {},
    ): String {
        val treatAsNativeToolTurn = hasNativeToolCalls || port.hasToolMarkup(handle)
        val finish = port.finish(handle, treatAsNativeToolTurn)
        if (finish.trailingFlush.isNotEmpty()) {
            emit(finish.trailingFlush)
        }
        return bufferedText()
    }

    fun bufferedText(): String = finishedBufferText + port.bufferedText(handle)
}

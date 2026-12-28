package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.CancellationException
import java.util.UUID

internal const val LLAMA_STEER_PREFILL_OPERATION: String = "llama.steer.prefill"

internal data class LlamaSteerPrefillFacts(
    val stoppedWithoutPrefix: Boolean,
    val continuationValid: Boolean,
    val revision: Long?,
    val storedRevision: Long?,
    val systemPrompt: String,
    val storedSystemPrompt: String?,
)

internal fun llamaSteerPrefillWhy(
    facts: LlamaSteerPrefillFacts,
    sessionMessages: List<AgentLoopMessage>,
    storedTranscript: List<AgentLoopMessage>,
): String {
    val prefixMismatchIndex =
        findPrefixMismatchIndex(
            sessionMessages = sessionMessages,
            storedTranscript = storedTranscript,
        )
    return when {
        facts.stoppedWithoutPrefix -> "stopped generation reused no kv prefix"
        !facts.continuationValid -> "kv continuation flag is false"
        facts.revision != facts.storedRevision -> "transcript revision changed"
        facts.systemPrompt != facts.storedSystemPrompt -> "system prompt changed"
        sessionMessages.size <= storedTranscript.size -> "follow-up transcript did not grow"
        prefixMismatchIndex >= 0 -> "prefix mismatch at $prefixMismatchIndex"
        else -> "kv continuation check failed"
    }
}

internal suspend fun emitLlamaSteerPrefillFallback(
    emit: EmitOperationOutcomeUseCase?,
    why: String,
) {
    if (emit == null) return
    try {
        emit(
            OperationOutcome(
                eventId = UUID.randomUUID().toString(),
                timestampMs = System.currentTimeMillis(),
                operationName = LLAMA_STEER_PREFILL_OPERATION,
                outcome = OperationOutcomeKind.FAILURE,
                failureClass = FailureClassification.EXPECTED,
                errorType = OperationErrorType.VALIDATION_FAILED,
                errorMessage = why,
                isTerminal = false,
            ),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (ignored: Exception) {
        // Telemetry persistence failure must not wedge the steered turn.
    }
}

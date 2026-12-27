package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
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
    // A stopped slice cleared the KV flag, so the steer-only arm must win over the shared decision.
    if (facts.stoppedWithoutPrefix) return "stopped generation reused no kv prefix"
    val prefixMismatchIndex =
        findPrefixMismatchIndex(
            sessionMessages = sessionMessages,
            storedTranscript = storedTranscript,
        )
    val decision =
        decideKvContinuation(
            inputs =
                KvContinuationInputs(
                    revision = facts.revision,
                    systemPrompt = facts.systemPrompt,
                    sessionMessages = sessionMessages,
                ),
            stored =
                StoredKvContinuation(
                    revision = facts.storedRevision,
                    systemPrompt = facts.storedSystemPrompt,
                    transcriptSize = storedTranscript.size,
                ),
            prefixMismatchIndex = prefixMismatchIndex,
            continuationValid = facts.continuationValid,
        )
    return decision.failureWhy ?: "kv continuation check failed"
}

internal suspend fun emitLlamaSteerPrefillFallback(
    emit: EmitOperationOutcomeUseCase?,
    why: String,
) {
    if (emit == null) return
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
}

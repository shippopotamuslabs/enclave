package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentManualCompactResult
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.inference.AgentArtifactStateAnchor
import com.browntowndev.enclave.domain.model.inference.AgentContextReference
import com.browntowndev.enclave.domain.model.inference.AgentLoopCompactionTrigger
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopStateLedger

internal fun FfiAgentRole.toDomainRole(): Role =
    when (this) {
        FfiAgentRole.USER -> Role.USER
        FfiAgentRole.ASSISTANT -> Role.ASSISTANT
        FfiAgentRole.SYSTEM -> Role.SYSTEM
        FfiAgentRole.TOOL -> Role.ASSISTANT
        FfiAgentRole.COMPACT_SUMMARY -> Role.USER
    }

internal fun FfiAgentMessage.toDomain(): AgentLoopMessage =
    AgentLoopMessage(
        id = id,
        role = role.toDomainRole(),
        content = content,
        metadataJson = metadataJson,
    )

internal fun FfiContextReference.toDomain(): AgentContextReference =
    AgentContextReference(
        id = id,
        kind = kind.name,
        title = title,
        byteLen = byteLen,
        tokenEstimate = tokenEstimate,
        preview = preview,
        retrievalHint = retrievalHint,
    )

internal fun FfiManualCompactResult.toDomain(events: List<AgentLoopEvent> = emptyList()): AgentManualCompactResult =
    AgentManualCompactResult(
        summaryRef = summaryRef,
        historyRef = historyRef,
        tokensBefore = tokensBefore.toInt(),
        tokensAfter = tokensAfter.toInt(),
        events = events,
    )

internal fun FfiCompactionTrigger.toDomain(): AgentLoopCompactionTrigger =
    when (this) {
        FfiCompactionTrigger.PREFLIGHT -> AgentLoopCompactionTrigger.PREFLIGHT
        FfiCompactionTrigger.MID_TURN -> AgentLoopCompactionTrigger.MID_TURN
        FfiCompactionTrigger.POST_TOOL_RESULT -> AgentLoopCompactionTrigger.POST_TOOL_RESULT
        FfiCompactionTrigger.MANUAL -> AgentLoopCompactionTrigger.MANUAL
    }

internal fun FfiStateLedger.toDomain(): AgentLoopStateLedger =
    AgentLoopStateLedger(
        objective = objective,
        constraints = constraints,
        decisions = decisions,
        openQuestions = openQuestions,
        touchedFiles = touchedFiles,
        toolDecisions = toolDecisions,
        artifactStates =
            artifactStates.map { anchor ->
                AgentArtifactStateAnchor(
                    artifactId = anchor.artifactId,
                    observedTotalBlocks = anchor.observedTotalBlocks,
                    lastBlockPreview = anchor.lastBlockPreview,
                    continuationInstruction = anchor.continuationInstruction,
                )
            },
        summaryRefs = summaryRefs,
        historyRefs = historyRefs,
        retired = retired,
        retirementArtifacts = retirementArtifacts,
    )

internal fun AgentException.toFailureKind(): ChatInferenceFailureKind =
    when (this) {
        is AgentException.CompactionFailed ->
            if (tier == "pipeline") ChatInferenceFailureKind.PROMPT_TOO_LARGE else ChatInferenceFailureKind.AGENT_INTERNAL
        is AgentException.ModelStopped ->
            if (reason == "max_tokens") ChatInferenceFailureKind.TOKEN_LIMIT else ChatInferenceFailureKind.MODEL_STOPPED
        is AgentException.GuardrailExceeded ->
            when (kind) {
                "model_api_retries_exhausted" -> ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED
                "max_tool_turns", "max_turns", "max_model_requests_per_turn" -> ChatInferenceFailureKind.AGENT_LIMIT
                else -> ChatInferenceFailureKind.AGENT_INTERNAL
            }
        is AgentException.ModelApiUnavailable -> ChatInferenceFailureKind.PROVIDER_UNAVAILABLE
        is AgentException.Internal,
        is AgentException.RepairFailed,
        is AgentException.InvalidTransition,
        is AgentException.ContextReferenceNotFound,
        -> ChatInferenceFailureKind.AGENT_INTERNAL
    }

internal fun AgentException.toDomainMessage(): String =
    when (this) {
        is AgentException.Internal -> detail
        is AgentException.GuardrailExceeded ->
            if (detail.isNullOrBlank()) {
                "Guardrail exceeded: $kind"
            } else {
                "Guardrail exceeded: $kind: $detail"
            }
        is AgentException.ModelStopped -> "Model stopped before completion: $reason"
        is AgentException.RepairFailed -> "Tool repair failed for '$name': $reason"
        is AgentException.CompactionFailed -> "Compaction failed (tier=$tier): $reason"
        is AgentException.InvalidTransition -> "Invalid state transition from '$from' to '$to'"
        is AgentException.ContextReferenceNotFound -> "Context reference not found: $referenceId"
        is AgentException.ModelApiUnavailable -> "Model API unavailable: $detail (attempts=$attempts)"
    }

private val PROVIDER_RETRY_KINDS =
    setOf(
        ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
        ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
    )

internal fun AgentException.toFailedEvent(
    message: String = toDomainMessage(),
    modelTurnError: Throwable? = null,
): AgentLoopEvent.Failed {
    val kind = toFailureKind()
    val cause =
        if (kind in PROVIDER_RETRY_KINDS && modelTurnError != null) {
            AgentFailureException(kind = kind, message = message, cause = modelTurnError)
        } else {
            AgentFailureException(kind = kind, message = message, cause = this)
        }
    return AgentLoopEvent.Failed(
        message = message,
        cause = cause,
        failureKind = kind,
    )
}

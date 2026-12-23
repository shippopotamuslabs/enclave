package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentManualCompactResult
import com.browntowndev.enclave.domain.model.chat.Role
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

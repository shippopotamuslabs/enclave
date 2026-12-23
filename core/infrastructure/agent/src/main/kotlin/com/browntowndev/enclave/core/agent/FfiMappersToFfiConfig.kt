package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopAgentConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopContextPolicyTier
import com.browntowndev.enclave.domain.model.inference.AgentLoopLongLoopPolicy
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionCapabilities
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionIoParams

internal fun Role.toFfi(): FfiAgentRole =
    when (this) {
        Role.USER -> FfiAgentRole.USER
        Role.ASSISTANT -> FfiAgentRole.ASSISTANT
        Role.SYSTEM -> FfiAgentRole.SYSTEM
    }

internal fun AgentLoopMessage.toFfi(): FfiAgentMessage =
    FfiAgentMessage(
        id = id,
        role = role.toFfi(),
        content = content,
        metadataJson = metadataJson,
    )

internal fun AgentLoopAgentConfig.toFfi(
    toolSemantics: FfiToolSemantics?,
    toolSpecs: List<FfiToolSpec>,
): FfiAgentConfig =
    FfiAgentConfig(
        maxTurns = maxTurns,
        thresholdRatio = thresholdRatio,
        microKeepRecent = microKeepRecent,
        toolRetryLimit = toolRetryLimit,
        modelApiRetryLimit = modelApiRetryLimit,
        modelApiRetryBaseDelayMs = modelApiRetryBaseDelayMs,
        toolSemantics = toolSemantics,
        toolSpecs = toolSpecs,
        toolCallFormat = toolCallFormat.toFfi(),
        toolResultBudgetCloudBytes = toolResultBudgetCloudBytes,
        toolResultBudgetRelaxedBytes = toolResultBudgetRelaxedBytes,
        toolResultTruncationPressureRatio = toolResultTruncationPressureRatio,
        midTurnThresholdRatio = midTurnThresholdRatio,
        postToolResultThresholdRatio = postToolResultThresholdRatio,
        manualCompactThresholdRatio = manualCompactThresholdRatio,
        allowFifoOnPreflight = allowFifoOnPreflight,
        allowFifoOnMidTurn = allowFifoOnMidTurn,
        allowFifoOnPostToolResult = allowFifoOnPostToolResult,
        requireSnapshotBeforeFifo = requireSnapshotBeforeFifo,
        enableContextStore = enableContextStore,
        enableStateLedger = enableStateLedger,
        enableToolSchemaDeferral = enableToolSchemaDeferral,
        enableFileCondensation = enableFileCondensation,
        enableManualCompact = enableManualCompact,
        toolSpillThresholdBytes = toolSpillThresholdBytes,
        terminalSpillThresholdBytes = terminalSpillThresholdBytes,
        historySnapshotThresholdTokens = historySnapshotThresholdTokens,
        fileOutlineThresholdTokens = fileOutlineThresholdTokens,
        promptCacheAnchorThresholdTokens = promptCacheAnchorThresholdTokens,
        outputReserveRatio = outputReserveRatio,
        outputReserveFloorTokens = outputReserveFloorTokens,
        outputReserveMaxTokens = outputReserveMaxTokens,
        preflightTokenThreshold = preflightTokenThreshold,
        midTurnTokenThreshold = midTurnTokenThreshold,
        postToolResultTokenThreshold = postToolResultTokenThreshold,
        messageThreshold = messageThreshold,
        retentionWindowTokens = retentionWindowTokens,
        maxModelRequestsPerTurn = maxModelRequestsPerTurn,
        enableLoopHooks = enableLoopHooks,
        enablePendingWorkGuard = enablePendingWorkGuard,
        longLoop = longLoop.toFfi(),
    )

internal fun AgentLoopLongLoopPolicy.toFfi(): FfiLongLoopPolicy =
    FfiLongLoopPolicy(
        maxToolTurns = maxToolTurns,
        sidecarByteBudgetPerCall = sidecarByteBudgetPerCall,
        sidecarTotalByteBudget = sidecarTotalByteBudget,
        summarizeAfterToolTurns = summarizeAfterToolTurns,
        compactEveryNToolTurns = compactEveryNToolTurns,
    )

internal fun AgentLoopSessionCapabilities.toFfi(): FfiSessionCapabilities =
    FfiSessionCapabilities(
        summarizationAllowed = summarizationAllowed,
        kvFixed = kvFixed,
        toolResultBudgetTokens = toolResultBudgetTokens,
        contextPolicyTier = contextPolicyTier.toFfi(),
        toolSchemaDeferralSupported = toolSchemaDeferralSupported,
        fileBackedContextSupported = fileBackedContextSupported,
        promptCacheSupported = promptCacheSupported,
        historyRewriteSupported = historyRewriteSupported,
        lifecycleHooksSupported = lifecycleHooksSupported,
    )

internal fun AgentLoopContextPolicyTier.toFfi(): FfiContextPolicyTier =
    when (this) {
        AgentLoopContextPolicyTier.HOSTED_MUTABLE -> FfiContextPolicyTier.HOSTED_MUTABLE
        AgentLoopContextPolicyTier.HOSTED_PROXY -> FfiContextPolicyTier.HOSTED_PROXY
        AgentLoopContextPolicyTier.LOCAL_MUTABLE -> FfiContextPolicyTier.LOCAL_MUTABLE
        AgentLoopContextPolicyTier.FIXED_KV -> FfiContextPolicyTier.FIXED_KV
        AgentLoopContextPolicyTier.HIGH_CONTEXT -> FfiContextPolicyTier.HIGH_CONTEXT
        AgentLoopContextPolicyTier.SMALL_CONTEXT -> FfiContextPolicyTier.SMALL_CONTEXT
    }

internal fun AgentLoopSessionIoParams.toFfi(): FfiSessionIoParams =
    FfiSessionIoParams(
        provider = provider,
        contextWindowTokens = contextWindowTokens,
        toolSchemas =
            toolSchemas.map { entry ->
                FfiToolSchemaEntry(
                    name = entry.name,
                    description = entry.description,
                    reproducible = entry.reproducible,
                    deferrable = entry.deferrable,
                    maxResultBytes = entry.maxResultBytes,
                )
            },
        systemPrompt = systemPrompt,
    )

internal fun AgentLoopSessionContext.toFfi(): FfiSessionContext =
    FfiSessionContext(
        chatId = chatId,
        userMessageId = userMessageId,
        assistantMessageId = assistantMessageId,
        historySnapshotIds = historySnapshotIds,
        pendingWork = pendingWork,
        forceFinishBlocked = forceFinishBlocked,
        includedFiles =
            includedFiles.map { file ->
                FfiIncludedFile(path = file.path, tokenEstimate = file.tokenEstimate, content = file.content)
            },
    )

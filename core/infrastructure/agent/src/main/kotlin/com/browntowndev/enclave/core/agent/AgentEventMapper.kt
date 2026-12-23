package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.core.logging.LoggingPort

object AgentEventMapper {
    private const val TAG = "AgentCore"

    fun toDomain(event: FfiAgentEvent): AgentLoopEvent? =
        when (event) {
            is FfiAgentEvent.TurnStarted ->
                AgentLoopEvent.TurnStarted(
                    index = event.turnIndex.toInt(),
                )
            is FfiAgentEvent.TurnCompleted ->
                AgentLoopEvent.TurnCompleted(
                    index = event.turnIndex.toInt(),
                    toolCallCount = event.toolCallCount.toInt(),
                    terminal = event.terminal,
                )
            is FfiAgentEvent.CompactionApplied ->
                AgentLoopEvent.CompactionApplied(
                    tier = event.event.tier.name,
                    tokensBefore = event.event.tokensBefore.toInt(),
                    tokensAfter = event.event.tokensAfter.toInt(),
                    trigger = event.event.trigger.name,
                )
            is FfiAgentEvent.ToolRepaired ->
                AgentLoopEvent.ToolRepaired(
                    originalName = event.originalName,
                    resolvedName = event.resolvedName,
                    confidence = event.confidence,
                )
            is FfiAgentEvent.KvCacheInvalidated -> AgentLoopEvent.KvCacheInvalidated(event.reason)
            is FfiAgentEvent.PreCompact -> AgentLoopEvent.PreCompact(event.trigger.name)
            is FfiAgentEvent.PostCompact ->
                AgentLoopEvent.PostCompact(
                    trigger = event.trigger.name,
                    summaryRef = event.summaryRef,
                    historyRef = event.historyRef,
                    transcriptRevisionAfter = event.transcriptRevisionAfter.toLong(),
                )
            is FfiAgentEvent.CompactionBoundary ->
                if (event.boundary.destructive) {
                    AgentLoopEvent.CompactionBoundaryApplied(
                        revisionAfter = event.boundary.revisionAfter.toLong(),
                    )
                } else {
                    null
                }
            is FfiAgentEvent.ContextPressure,
            is FfiAgentEvent.ToolSoftFailure,
            is FfiAgentEvent.HookInvoked,
            is FfiAgentEvent.ToolPolicyDenied,
            is FfiAgentEvent.ToolTimedOut,
            -> null
            is FfiAgentEvent.VisibleAssistantText ->
                AgentLoopEvent.TextToken(event.text)
            is FfiAgentEvent.ModelApiRetryScheduled ->
                AgentLoopEvent.ModelApiRetryScheduled(
                    attempt = event.attempt.toInt(),
                    maxAttempts = event.maxAttempts.toInt(),
                    delayMs = event.delayMs.toLong(),
                    reason = event.reason,
                )
        }

    fun log(
        event: FfiAgentEvent,
        loggingPort: LoggingPort,
    ) {
        if (!logCompactionEvent(event, loggingPort)) {
            logDomainEvent(event, loggingPort)
        }
    }

    private fun logCompactionEvent(
        event: FfiAgentEvent,
        loggingPort: LoggingPort,
    ): Boolean =
        when (event) {
            is FfiAgentEvent.CompactionApplied -> {
                loggingPort.info(
                    TAG,
                    "compaction_applied tier=${event.event.tier.name} " +
                        "trigger=${event.event.trigger.name} " +
                        "tokensBefore=${event.event.tokensBefore} tokensAfter=${event.event.tokensAfter}",
                )
                true
            }
            is FfiAgentEvent.KvCacheInvalidated -> {
                loggingPort.info(TAG, "kv_cache_invalidated reason=${event.reason}")
                true
            }
            is FfiAgentEvent.ContextPressure -> {
                loggingPort.debug(TAG, "context_pressure ratio=${event.ratio}")
                true
            }
            is FfiAgentEvent.CompactionBoundary -> {
                loggingPort.debug(
                    TAG,
                    "compaction_boundary id=${event.boundary.boundaryId} " +
                        "revision=${event.boundary.revisionBefore}->${event.boundary.revisionAfter} " +
                        "trigger=${event.boundary.trigger.name} destructive=${event.boundary.destructive}",
                )
                true
            }
            is FfiAgentEvent.PreCompact -> {
                loggingPort.debug(TAG, "pre_compact trigger=${event.trigger.name}")
                true
            }
            is FfiAgentEvent.PostCompact -> {
                loggingPort.debug(TAG, "post_compact trigger=${event.trigger.name} historyRef=${event.historyRef}")
                true
            }
            else -> false
        }

    private fun logDomainEvent(
        event: FfiAgentEvent,
        loggingPort: LoggingPort,
    ) {
        when (event) {
            is FfiAgentEvent.ToolRepaired ->
                loggingPort.info(
                    TAG,
                    "tool_repaired original=${event.originalName} " +
                        "resolved=${event.resolvedName} confidence=${event.confidence}",
                )
            is FfiAgentEvent.ToolSoftFailure ->
                loggingPort.warning(
                    TAG,
                    "tool_soft_failure tool=${event.toolName} turn=${event.turnIndex}",
                )
            is FfiAgentEvent.HookInvoked ->
                loggingPort.debug(TAG, "hook_invoked checkpoint=${event.checkpoint}")
            is FfiAgentEvent.ToolPolicyDenied ->
                loggingPort.warning(TAG, "tool_policy_denied tool=${event.toolName}")
            is FfiAgentEvent.ToolTimedOut ->
                loggingPort.warning(
                    TAG,
                    "tool_timed_out tool=${event.toolName} timeoutMs=${event.timeoutMs}",
                )
            is FfiAgentEvent.ModelApiRetryScheduled ->
                loggingPort.warning(
                    TAG,
                    "model_api_retry_scheduled attempt=${event.attempt}/${event.maxAttempts} " +
                        "delayMs=${event.delayMs} reason=${event.reason}",
                )
            is FfiAgentEvent.VisibleAssistantText,
            is FfiAgentEvent.TurnStarted,
            is FfiAgentEvent.TurnCompleted,
            is FfiAgentEvent.CompactionApplied,
            is FfiAgentEvent.KvCacheInvalidated,
            is FfiAgentEvent.ContextPressure,
            is FfiAgentEvent.CompactionBoundary,
            is FfiAgentEvent.PreCompact,
            is FfiAgentEvent.PostCompact,
            -> Unit
        }
    }
}

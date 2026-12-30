package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.toActiveChatTurnKey
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitCloudSteerDiscardSafely
import com.browntowndev.enclave.application.telemetry.emitCloudSteerSuccessSafely
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.emitInferenceExecutionOutcome
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.inferenceFailureErrorType
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.sanitizeTelemetryProvider
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import kotlinx.coroutines.CancellationException
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnLifecycleEvent
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentSummaryRequest
import com.browntowndev.enclave.domain.model.inference.AgentSummaryResult
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetryCostSource
import com.browntowndev.enclave.domain.util.HarnessOutputSanitizer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Agent-loop host callbacks for [RustLoopInferenceService]: the per-turn
 * model-turn bridge (harness-output sanitizing, provider transcript
 * capture, telemetry sequencing), tool execution delegation, tool-result
 * side effects, and compaction summaries. Extracted verbatim from
 * RustLoopInferenceService (ENC-918 slice 1); per-prompt state stays
 * owned by the service and is passed in, and context sidecars remain
 * built by the service because they mutate its offline-session flag.
 */
// ENC-943 (LongParameterList, 17 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
// ENC-1259 (TooManyFunctions): Cohesive agent-loop host surface; resolveSteerFeed is the shared guard for the folded-steer callbacks.; grouping rejected: extracting it would scatter the steer callbacks from the host state they resolve.
@Suppress("LongParameterList", "TooManyFunctions")
internal class RustLoopAgentLoopHost(
    private val inner: RustCompatibleInferenceService,
    private val options: GenerationOptions,
    private val taintTracker: AgentTurnTaintTracker,
    private val rustLoopToolExecutor: RustLoopToolExecutor,
    private val compactionSummarizerDelegate: RustLoopCompactionSummarizer,
    private val rollingSummarizer: RollingSummarizer,
    private val transcriptBuilder: RustLoopTranscriptBuilder,
    private val modelType: ModelType,
    private val toolActivationRegistry: ToolSessionActivationRegistry,
    private val harnessOutputBuffer: HarnessOutputSanitizer.StreamBuffer,
    private val modelTurnInProgress: AtomicBoolean,
    private val telemetrySequenceIndex: AtomicInteger,
    private val buildContextSidecars: suspend (contextReferenceIds: List<String>) -> String?,
    private val onProviderTranscript: (List<ChatMessage>) -> Unit,
    private val sendEvent: suspend (InferenceEvent) -> Unit,
    private val telemetry: Telemetry,
    private val cloudTurnSteerFeed: CloudTurnSteerFeed? = null,
    private val providerLabel: String = "",
    private val onAttemptOutcomeEmitted: (isFailure: Boolean) -> Unit = {},
) : AgentLoopHostCallbacks {
    override suspend fun completeModelTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        activeToolNames: List<String>,
        allowToolCall: Boolean,
        contextReferenceIds: List<String>,
        cacheHints: List<String>,
        transcriptRevision: Long,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        onLifecycleEvent: suspend (AgentModelTurnLifecycleEvent) -> Unit,
    ): AgentModelTurnResult {
        // Reset on this producer coroutine, which owns every buffer
        // append. The collector coroutine lags the producer, so
        // resetting from its TurnStarted handling raced these appends.
        harnessOutputBuffer.reset()
        modelTurnInProgress.set(true)
        val turnOptions =
            options.copy(
                telemetrySequenceIndex = telemetrySequenceIndex.get(),
                transcriptRevision = transcriptRevision,
            )
        val attemptStartedAtMs = System.currentTimeMillis()
        logCacheHintsIfPresent(cacheHints)
        val result =
            try {
                executeInnerTurn(
                    sessionMessages = sessionMessages,
                    systemPrompt = systemPrompt,
                    activeToolNames = activeToolNames,
                    allowToolCall = allowToolCall,
                    contextReferenceIds = contextReferenceIds,
                    turnOptions = turnOptions,
                    onTextToken = onTextToken,
                    onThinkingToken = onThinkingToken,
                    onLifecycleEvent = onLifecycleEvent,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitAttemptOutcome(attemptStartedAtMs, result = null, failure = e)
                throw e
            } finally {
                val trailingHarnessText = harnessOutputBuffer.flush()
                if (trailingHarnessText.isNotEmpty()) {
                    onTextToken(trailingHarnessText)
                }
                modelTurnInProgress.set(false)
            }
        emitAttemptOutcome(attemptStartedAtMs, result = result, failure = null)
        onProviderTranscript(transcriptBuilder.buildProviderTranscript(sessionMessages, result))
        result.telemetry?.let { telemetry ->
            onLifecycleEvent(AgentModelTurnLifecycleEvent.TelemetryCaptured(telemetry, modelType))
        }
        telemetrySequenceIndex.incrementAndGet()
        return result
    }

    @Suppress("LongParameterList")
    private suspend fun executeInnerTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        activeToolNames: List<String>,
        allowToolCall: Boolean,
        contextReferenceIds: List<String>,
        turnOptions: GenerationOptions,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        onLifecycleEvent: suspend (AgentModelTurnLifecycleEvent) -> Unit,
    ): AgentModelTurnResult =
        inner.completeSingleTurn(
            sessionMessages = sessionMessages,
            systemPrompt = systemPrompt,
            contextSidecars = buildContextSidecars(contextReferenceIds),
            availableTools = wireToolsForRequest(activeToolNames = activeToolNames),
            allowToolCall = allowToolCall,
            onTextToken = { token ->
                val cleaned = harnessOutputBuffer.append(token)
                if (cleaned.isNotEmpty()) {
                    onTextToken(cleaned)
                }
            },
            onThinkingToken = onThinkingToken,
            options = turnOptions,
            // ENC-1239: mapped lifecycle signals ride the caller's token
            // channel in emission order (RustLoopLifecycleEventMapper),
            // never the direct inference send. F1: drain sanitizer-held
            // text first, so no signal enqueues ahead of slice text the
            // buffer is still holding (it would otherwise flush only in
            // the finally below, after the boundary). Direct-routed
            // variants keep the legacy send.
            onLifecycleEvent = { event ->
                when (val route = RustLoopLifecycleEventMapper.map(event)) {
                    is RustLoopLifecycleEventMapper.Route.Mapped -> {
                        val heldText = harnessOutputBuffer.flush()
                        if (heldText.isNotEmpty()) {
                            onTextToken(heldText)
                        }
                        onLifecycleEvent(route.event)
                    }
                    RustLoopLifecycleEventMapper.Route.Direct -> sendEvent(event)
                }
            },
        )

    private suspend fun emitAttemptOutcome(
        startedAtMs: Long,
        result: AgentModelTurnResult?,
        failure: Exception?,
    ) {
        val attemptProvider =
            sanitizeTelemetryProvider(
                rawUrl = inner.telemetryProvider ?: inner.baseUrl,
                fallback = providerLabel.ifBlank { "unknown" },
            )
        val failureKind = (failure as? AgentFailureException)?.kind
        val reportedCost =
            result?.usage?.reportedCostUsd
                ?: result?.telemetry?.takeIf { it.costSource == TelemetryCostSource.PROVIDER }?.costUsd
        telemetry.emitInferenceExecutionOutcome(
            startedAtMs = startedAtMs,
            provider = attemptProvider,
            modelId = resolveAttemptModelId(resultModelId = result?.resolvedModelId),
            success = failure == null,
            tokenCount = result?.usage?.outputTokens ?: result?.telemetry?.outputTokens,
            costUsd = reportedCost,
            inputTokens = result?.usage?.inputTokens ?: result?.telemetry?.inputTokens,
            cacheReadInputTokens =
                result?.usage?.cacheReadInputTokens ?: result?.telemetry?.cacheReadInputTokens,
            baseUrl = inner.baseUrl,
            errorType = failure?.let { inferenceFailureErrorType(failureKind = failureKind, cause = it) },
            providerLabel = providerLabel.ifBlank { null },
        )
        onAttemptOutcomeEmitted(failure != null)
    }

    override suspend fun executeTools(calls: List<AgentToolCall>): List<AgentToolResult> =
        rustLoopToolExecutor.executeToolsWithTaintGuard(calls = calls, options = options, taintTracker = taintTracker)

    override suspend fun onToolResult(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
    ) {
        rustLoopToolExecutor.emitToolSideEffects(
            toolName = toolName,
            argumentsJson = argumentsJson,
            resultJson = resultJson,
            options = options,
            emit = sendEvent,
        )
    }

    override suspend fun pendingCloudSteer(): CloudSteerSubmit? {
        val key = options.toActiveChatTurnKey() ?: return null
        return cloudTurnSteerFeed?.peek(key)
    }

    override suspend fun onCloudSteerFolded(steerId: String) {
        val (key, feed) = resolveSteerFeed(steerId, "cloud_steer_fold_consume_missed") ?: return
        if (feed.consumeFolded(key, steerId)) {
            emitCloudSteerSuccess()
        } else {
            // ENC-1259 / ENC-1282: the host pending steer was not this id (already
            // consumed, retracted, or no live session). The steer stays
            // wherever the session left it; only the id is logged.
            DebugLog.w(
                TAG,
                "cloud_steer_fold_consume_missed steerId=$steerId reason=consume_returned_false",
            )
            emitCloudSteerDiscard(OperationErrorType.CLOUD_STEER_CONSUME_RETURNED_FALSE)
        }
    }

    override suspend fun onCloudSteerFoldFailed(steerId: String) {
        val (key, feed) = resolveSteerFeed(steerId, "cloud_steer_fold_rollback_missed") ?: return
        if (feed.rollbackFolded(key, steerId)) {
            emitCloudSteerSuccess()
        } else {
            // ENC-1259 / ENC-1282: this steer was not fold-consumed host-side, so no
            // pending steer was restored for the retry/settle-degrade path.
            DebugLog.w(
                TAG,
                "cloud_steer_fold_rollback_missed steerId=$steerId reason=rollback_returned_false",
            )
            emitCloudSteerDiscard(OperationErrorType.CLOUD_STEER_ROLLBACK_RETURNED_FALSE)
        }
    }

    // ENC-1259 / ENC-1282: resolve the turn key and steer feed for a folded callback.
    // A missing key or feed logs one missed warning under [missedEvent], emits a
    // bounded OperationOutcome, and returns null without touching steer state.
    private suspend fun resolveSteerFeed(
        steerId: String,
        missedEvent: String,
    ): Pair<ActiveChatTurnKey, CloudTurnSteerFeed>? {
        val key = options.toActiveChatTurnKey()
        if (key == null) {
            DebugLog.w(
                TAG,
                "$missedEvent steerId=$steerId reason=no_turn_key",
            )
            emitCloudSteerDiscard(OperationErrorType.CLOUD_STEER_NO_TURN_KEY)
            return null
        }
        val feed = cloudTurnSteerFeed
        if (feed == null) {
            DebugLog.w(
                TAG,
                "$missedEvent steerId=$steerId reason=no_feed",
            )
            emitCloudSteerDiscard(OperationErrorType.CLOUD_STEER_NO_FEED)
            return null
        }
        return key to feed
    }

    private suspend fun emitCloudSteerDiscard(errorType: OperationErrorType) {
        telemetry.emitCloudSteerDiscardSafely(
            errorType = errorType,
            timestampMs = System.currentTimeMillis(),
            onFailure = { emitFailure ->
                DebugLog.w(
                    TAG,
                    "Failed to emit cloud steer outcome (${errorType.code}): ${emitFailure::class.simpleName}",
                )
            },
        )
    }

    private suspend fun emitCloudSteerSuccess() {
        telemetry.emitCloudSteerSuccessSafely(
            timestampMs = System.currentTimeMillis(),
            onFailure = { emitFailure ->
                DebugLog.w(
                    TAG,
                    "Failed to emit cloud steer success outcome: ${emitFailure::class.simpleName}",
                )
            },
        )
    }

    companion object {
        private const val TAG = "RustLoopAgentLoopHost"
    }

    override suspend fun summarize(request: AgentSummaryRequest): AgentSummaryResult {
        val messages = request.messagesToSummarize.map { it.toChatMessage() }
        val prompt =
            rollingSummarizer.buildAgentSummaryPrompt(
                messages = messages,
                instruction = request.instruction,
                focusInstruction = request.focusInstruction,
                historyRef = request.historyRef,
                stateLedger = request.stateLedger,
                trigger = request.trigger,
            )
        val summaryText =
            compactionSummarizerDelegate.summarizeCompaction(
                messages = messages,
                prompt = prompt,
                request = request,
            )
        return AgentSummaryResult(
            summaryText = summaryText.orEmpty(),
            lastMessageId = request.lastMessageId,
        )
    }

    /**
     * Prompt-start wire tool prefix (ENC-1318): captured eagerly when the host
     * is constructed at turn start (immediately after `seedRustLoopTurn` seeds
     * [toolActivationRegistry]), so even if a tool call runs before the first
     * `completeModelTurn`, mid-turn activations never mutate the provider
     * `tools[]` prefix.
     */
    private val frozenTurnWireTools: List<ToolDefinition> =
        run {
            val poolByName = toolDefinitionLookupPool(options).associateBy { it.name }
            toolActivationRegistry
                .orderedActiveNames()
                .sorted()
                .mapNotNull { poolByName[it] }
        }

    /**
     * Returns the turn's prefix-stable wire tool list (ENC-1318). Uses
     * [frozenTurnWireTools] when the registry was seeded at turn start; falls
     * back to sorted [activeToolNames] only when callers drive this callback
     * without a seeded registry.
     */
    private fun wireToolsForRequest(activeToolNames: List<String>): List<ToolDefinition> {
        if (frozenTurnWireTools.isNotEmpty()) return frozenTurnWireTools
        val poolByName = toolDefinitionLookupPool(options).associateBy { it.name }
        return activeToolNames.sorted().mapNotNull { poolByName[it] }
    }

    private fun resolveAttemptModelId(resultModelId: String?): String =
        resultModelId?.takeIf { it.isNotBlank() }
            ?: inner.resolvedModelId?.takeIf { it.isNotBlank() }
            ?: modelType.name

    private fun logCacheHintsIfPresent(cacheHints: List<String>) {
        if (cacheHints.isEmpty()) return
        DebugLog.d(
            tag = "PROMPT_CACHE",
            message = cacheHints.joinToString(),
        )
    }
}

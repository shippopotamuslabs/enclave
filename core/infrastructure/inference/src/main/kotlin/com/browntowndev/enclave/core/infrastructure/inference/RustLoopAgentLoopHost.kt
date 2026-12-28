package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage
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
// ENC-1239 (TooManyFunctions, 11 functions): forwardLifecycleEvent is the in-turn counterpart of the sendEvent deliveries; grouping rejected: splitting would scatter one turn's event routing across delegates.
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
    private val loggingPort: LoggingPort,
    private val toolActivationRegistry: ToolSessionActivationRegistry,
    private val harnessOutputBuffer: HarnessOutputSanitizer.StreamBuffer,
    private val modelTurnInProgress: AtomicBoolean,
    private val telemetrySequenceIndex: AtomicInteger,
    private val buildContextSidecars: suspend (contextReferenceIds: List<String>) -> String?,
    private val onProviderTranscript: (List<ChatMessage>) -> Unit,
    private val sendEvent: suspend (InferenceEvent) -> Unit,
    private val cloudTurnSteerFeed: CloudTurnSteerFeed? = null,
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
        logCacheHintsIfPresent(cacheHints)
        val result =
            try {
                inner.completeSingleTurn(
                    sessionMessages = sessionMessages,
                    systemPrompt = systemPrompt,
                    contextSidecars = buildContextSidecars(contextReferenceIds),
                    availableTools =
                        wireToolsForRequest(
                            activeToolNames = activeToolNames,
                        ),
                    allowToolCall = allowToolCall,
                    onTextToken = { token ->
                        val cleaned = harnessOutputBuffer.append(token)
                        if (cleaned.isNotEmpty()) {
                            onTextToken(cleaned)
                        }
                    },
                    onThinkingToken = onThinkingToken,
                    options = turnOptions,
                    // ENC-1239: lifecycle signals ride the caller's token channel
                    // (see forwardLifecycleEvent), never the direct inference send.
                    onLifecycleEvent = { event -> forwardLifecycleEvent(event, onLifecycleEvent) },
                )
            } finally {
                val trailingHarnessText = harnessOutputBuffer.flush()
                if (trailingHarnessText.isNotEmpty()) {
                    onTextToken(trailingHarnessText)
                }
                modelTurnInProgress.set(false)
            }
        onProviderTranscript(transcriptBuilder.buildProviderTranscript(sessionMessages, result))
        result.telemetry?.let { telemetry ->
            onLifecycleEvent(AgentModelTurnLifecycleEvent.TelemetryCaptured(telemetry, modelType))
        }
        telemetrySequenceIndex.incrementAndGet()
        return result
    }

    /**
     * ENC-1239: a lifecycle signal emitted inside the turn must observe the
     * same order as the tokens that already streamed. Token callbacks enqueue
     * on the agent-loop channel, whose collector forwards to the inference
     * channel afterwards; sending a boundary straight to the inference
     * channel let it overtake a short stopped slice still buffered in the
     * agent channel, so the accumulator never split the slice. Mapped
     * signals therefore go through the caller's [onLifecycleEvent] (the
     * token channel in production drivers); unmapped types keep the legacy
     * direct send so no provider signal is dropped.
     */
    private suspend fun forwardLifecycleEvent(
        event: InferenceEvent,
        onLifecycleEvent: suspend (AgentModelTurnLifecycleEvent) -> Unit,
    ) {
        when (event) {
            is InferenceEvent.EngineLoading ->
                onLifecycleEvent(AgentModelTurnLifecycleEvent.EngineLoading(event.modelType))
            is InferenceEvent.Processing ->
                onLifecycleEvent(AgentModelTurnLifecycleEvent.Processing(event.modelType))
            is InferenceEvent.AnswerStreamBoundary ->
                onLifecycleEvent(AgentModelTurnLifecycleEvent.AnswerStreamBoundary(event.modelType))
            is InferenceEvent.TelemetryCaptured ->
                onLifecycleEvent(
                    AgentModelTurnLifecycleEvent.TelemetryCaptured(event.telemetry, event.modelType),
                )
            else -> sendEvent(event)
        }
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
        val key = turnKey() ?: return null
        return cloudTurnSteerFeed?.peek(key)
    }

    override suspend fun onCloudSteerFolded(steerId: String) {
        val key = turnKey() ?: return
        cloudTurnSteerFeed?.consumeFolded(key, steerId)
    }

    override suspend fun onCloudSteerFoldFailed(steerId: String) {
        val key = turnKey() ?: return
        cloudTurnSteerFeed?.rollbackFolded(key, steerId)
    }

    private fun turnKey(): ActiveChatTurnKey? {
        val chatId = options.chatId ?: return null
        val assistantMessageId = options.assistantMessageId ?: return null
        return ActiveChatTurnKey(chatId, assistantMessageId)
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
     * Session append-only wire registry: preload ∪ tools activated via [tool_discovery_tool] this prompt.
     */
    private fun wireToolsForRequest(activeToolNames: List<String>): List<ToolDefinition> {
        val poolByName = toolDefinitionLookupPool(options).associateBy { it.name }
        // Wire tools are seeded once per prompt from the host activation
        // registry (preparer preloads + search activations during the prompt)
        // and sorted for prompt-cache stability across turns. Engine active
        // names (ENC-305) only seed the wire list when the registry is empty
        // (callers driving the callback without a seeded registry).
        val registryNames = toolActivationRegistry.orderedActiveNames()
        val names = if (registryNames.isNotEmpty()) registryNames else activeToolNames
        return names.sorted().mapNotNull { poolByName[it] }
    }

    private fun logCacheHintsIfPresent(cacheHints: List<String>) {
        if (cacheHints.isEmpty()) return
        loggingPort.debug(
            tag = "PROMPT_CACHE",
            message = cacheHints.joinToString(),
        )
    }
}

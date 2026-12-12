package com.browntowndev.enclave.core.infrastructure.inference
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity

import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentContextReference
import com.browntowndev.enclave.domain.model.inference.AgentLoopAgentConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopContextPolicyTier
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopWireKeys
import com.browntowndev.enclave.domain.model.inference.ContextReferenceNotFoundException
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionCapabilities
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionIoParams
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentSummaryRequest
import com.browntowndev.enclave.domain.model.inference.AgentSummaryResult
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.UtilityOnnxRuntimeRequirements
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.CommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.DenyOutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.port.repository.NoopDeviceEnvironmentRepository
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.domain.util.ContextWindowPlanner
import com.browntowndev.enclave.domain.util.HarnessOutputSanitizer
import com.browntowndev.enclave.application.usecase.chat.InferencePromptContentBuilder
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.NoopMonotonicToolActivationPort
import com.browntowndev.enclave.application.usecase.chat.RetrievalHintActivation
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.domain.util.AppendBlocksToolResultParser
import com.browntowndev.enclave.domain.util.MediaResultParser
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ContextSidecarCompaction
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.clearAppendOnlyOnRustCompactionBoundary
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.resetAppendOnlyForNewPrompt
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.emitInferenceExecutionOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Provider

private const val TAG = "RustLoopInferenceService"
private const val DEFAULT_CONTEXT_WINDOW = 128_000
private const val HIGH_CONTEXT_WINDOW_THRESHOLD = 128_000
/** Matches agent_core [`DEFAULT_TOOL_OUTPUT_TTL_TURNS`]. */
private const val CONTEXT_REFERENCE_TTL_TURNS = 2
private const val CONTEXT_REFERENCE_POLICY_PREAMBLE =
    "Reference policy: IDs are exact lookups only—never browse. " +
        "For conversation history use search_chat_history. " +
        "Tool-output references expire after $CONTEXT_REFERENCE_TTL_TURNS user turns. " +
        "The file context index is incremental (ref + delta); read the ref for the full catalog."
private const val CONTEXT_REFERENCE_NOT_FOUND_JSON =
    """{"error":"context_reference_not_found","hint":"This tool is not a search tool. """ +
        """Use search_chat_history for past conversations, web_search for web facts, """ +
        """or tool_discovery_tool for hidden tools."}"""
private const val OUTBOUND_TOOL_BLOCKED_JSON =
    """{"error":"outbound_tool_blocked","reason":"User declined outbound network request after private vault access."}"""

private val INTERNET_DEPENDENT_TOOL_NAMES =
    setOf(
        ToolDefinition.WEB_SEARCH.name,
        ToolDefinition.WEB_EXTRACT.name,
        ToolDefinition.X_SEARCH.name,
        ToolDefinition.X_GET_THREAD.name,
        ToolDefinition.X_TRENDING.name,
        ToolDefinition.X_USER_TWEETS.name,
        ToolDefinition.X_MENTION_SEARCH.name,
        ToolDefinition.START_CODING_SESSION.name,
        ToolDefinition.RUN_COMMAND.name,
        ToolDefinition.READ_FILE.name,
        ToolDefinition.WRITE_FILE.name,
        ToolDefinition.EDIT_FILE.name,
        ToolDefinition.LIST_PROCESSES.name,
        ToolDefinition.READ_PROCESS_LOG.name,
        ToolDefinition.KILL_PROCESS.name,
        ToolDefinition.CODING_SESSION_STATUS.name,
        ToolDefinition.SET_CODING_TODOS.name,
        ToolDefinition.STOP_CODING_SESSION.name,
    )

/**
 * Wraps a [RustCompatibleInferenceService] (provider model turn) and [AgentLoopPort]
 * (Rust session engine) into a single [LlmInferencePort].
 *
 * History, compaction, tool retry, and KV-cache tracking are all delegated to the Rust
 * engine. Kotlin handles model I/O and tool execution at each callback boundary.
 */
@Suppress("LargeClass", "TooManyFunctions")
class RustLoopInferenceService(
    private val inner: RustCompatibleInferenceService,
    private val agentLoopPort: AgentLoopPort,
    private val toolExecutor: ToolExecutorPort,
    private val loggingPort: LoggingPort,
    private val provider: String,
    private val modelType: ModelType,
    private val inferenceFactoryProvider: Provider<InferenceFactoryPort>,
    private val rollingSummarizer: RollingSummarizer,
    private val resolveCompactionSummaryModel: ResolveCompactionSummaryModelUseCase,
    private val compactionSummarizer: CompactionSummarizerPort = CompactionSummarizerPort.Dummy,
    private val deviceMemoryProbe: DeviceMemoryProbePort = DeviceMemoryProbePort.Permissive,
    private val committedInferencePrompts: CommittedInferencePromptPort = NoopCommittedInferencePromptPort,
    private val committedInferenceTranscripts: CommittedInferenceTranscriptPort = NoopCommittedInferenceTranscriptPort,
    private val telemetryEventPort: TelemetryEventPort? = null,
    private val deviceEnvironmentRepository: DeviceEnvironmentPort = NoopDeviceEnvironmentRepository,
    private val embeddingEnginePort: EmbeddingEnginePort,
    private val monotonicToolActivation: MonotonicToolActivationPort = NoopMonotonicToolActivationPort,
    private val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort = NoopToolSearchEmbeddingCachePort,
    private val outboundToolConfirmationPort: OutboundToolConfirmationPort = DenyOutboundToolConfirmationPort,
) : RustCompatibleInferenceService {
    override val baseUrl: String?
        get() = inner.baseUrl

    private val conversationHistory = mutableListOf<ChatMessage>()
    private val toolActivationRegistry = ToolSessionActivationRegistry(monotonicToolActivation)
    private val searchToolsHostCoordinator =
        SearchToolsHostCoordinator(
            embeddingEngine = embeddingEnginePort,
            embeddingCache = toolSearchEmbeddingCache,
        )
    private var lastSeenRevision = 0L
    private var latestProviderTranscript: List<ChatMessage> = emptyList()
    private var hasBeenOfflineInSession = false

    override fun sendPrompt(
        prompt: String,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> = sendPrompt(prompt, GenerationOptions(reasoningBudget = 0), closeConversation)

    override fun sendPrompt(
        prompt: String,
        options: GenerationOptions,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> =
        channelFlow {
            val startedAtMs = System.currentTimeMillis()
            try {
                inner.resetAppendOnlyForNewPrompt(options.chatId)
                toolActivationRegistry.seedTurn(options.activeTools.map { it.name })
                val taintTracker = AgentTurnTaintTracker()
                if (options.hasUntrustedContext || options.includedFiles.isNotEmpty() || prompt.contains("File attached:")) {
                    taintTracker.markUntrustedExternalContent()
                }
                val history = buildHistory(options.chatId)
                val userContent = buildUserContent(prompt, options)
                val initialMessages = history + listOf(ChatMessage(Role.USER, userContent))
                val config = buildAgentLoopConfig(options, resolveUtilitySummarizerCapability())
                val assistantText = StringBuilder()
                val sessionTurnIndex = AtomicInteger(0)
                val harnessOutputBuffer = HarnessOutputSanitizer.StreamBuffer()
                val modelTurnInProgress = AtomicBoolean(false)

                var telemetrySequenceIndex = 0
                val host =
                    object : AgentLoopHostCallbacks {
                        override suspend fun completeModelTurn(
                            sessionMessages: List<AgentLoopMessage>,
                            systemPrompt: String,
                            toolsSchemaJson: String,
                            allowToolCall: Boolean,
                            contextReferences: List<AgentContextReference>,
                            stateLedgerJson: String?,
                            toolContextIndexJson: String?,
                            fileContextIndexJson: String?,
                            cacheHints: List<String>,
                            transcriptRevision: Long,
                            onTextToken: suspend (String) -> Unit,
                            onThinkingToken: suspend (String) -> Unit,
                        ): AgentModelTurnResult {
                            // Reset on this producer coroutine, which owns every buffer
                            // append. The collector coroutine lags the producer, so
                            // resetting from its TurnStarted handling raced these appends.
                            harnessOutputBuffer.reset()
                            modelTurnInProgress.set(true)
                            val turnOptions =
                                options.copy(
                                    assistantMessageId = options.assistantMessageId,
                                    chatId = options.chatId,
                                    telemetrySequenceIndex = telemetrySequenceIndex,
                                    transcriptRevision = transcriptRevision,
                                )
                            logCacheHintsIfPresent(cacheHints)
                            val result =
                                try {
                                    inner.completeSingleTurn(
                                        sessionMessages = sessionMessages,
                                        systemPrompt = systemPrompt,
                                        contextSidecars =
                                            buildContextSidecars(
                                                contextReferences = contextReferences,
                                                stateLedgerJson = stateLedgerJson,
                                                toolContextIndexJson = toolContextIndexJson,
                                                fileContextIndexJson = fileContextIndexJson,
                                                cacheHints = cacheHints,
                                            ),
                                        availableTools =
                                            wireToolsForRequest(
                                                options = options,
                                                toolContextIndexJson = toolContextIndexJson,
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
                                        onLifecycleEvent = { event -> send(event) },
                                    )
                                } finally {
                                    val trailingHarnessText = harnessOutputBuffer.flush()
                                    if (trailingHarnessText.isNotEmpty()) {
                                        onTextToken(trailingHarnessText)
                                    }
                                    modelTurnInProgress.set(false)
                                }
                            latestProviderTranscript = buildProviderTranscript(sessionMessages, result)
                            result.telemetry?.let { telemetry ->
                                send(InferenceEvent.TelemetryCaptured(telemetry, modelType))
                            }
                            telemetrySequenceIndex++
                            return result
                        }

                        override suspend fun executeTools(calls: List<AgentToolCall>): List<AgentToolResult> =
                            executeToolsWithTaintGuard(calls, options, taintTracker)

                        override suspend fun onToolResult(
                            toolName: String,
                            argumentsJson: String,
                            resultJson: String,
                        ) {
                            emitToolSideEffects(toolName, argumentsJson, resultJson, options) { send(it) }
                        }

                        override suspend fun summarize(request: AgentSummaryRequest): AgentSummaryResult {
                            val messages = request.messagesToSummarize.map { it.toChatMessage() }
                            val prompt =
                                rollingSummarizer.buildAgentSummaryPrompt(
                                    messages = messages,
                                    instruction = request.instruction,
                                    focusInstruction = request.focusInstruction,
                                    historyRef = request.historyRef,
                                    stateLedgerSnapshotJson = request.stateLedgerSnapshotJson,
                                    trigger = request.trigger,
                                )
                            val summaryText =
                                when {
                                    provider == "LLAMA" && shouldUseUtilityCompactionSummarizer() -> {
                                        loggingPort.debug(
                                            TAG,
                                            "compaction_summary lane=utility_onnx messageCount=${messages.size} " +
                                                "trigger=${request.trigger.name}",
                                        )
                                        compactionSummarizer.summarize(prompt)
                                    }
                                    provider != "LLAMA" ->
                                        runHostedCompactionSummary(
                                            messages = messages,
                                            request = request,
                                        )
                                    else -> {
                                        loggingPort.debug(
                                            TAG,
                                            "compaction_summary lane=skipped provider=$provider " +
                                                "messageCount=${messages.size} trigger=${request.trigger.name}",
                                        )
                                        null
                                    }
                                }
                            return AgentSummaryResult(
                                summaryText = summaryText.orEmpty(),
                                lastMessageId = request.lastMessageId,
                            )
                        }
                    }

                val sessionContext = buildSessionContext(options)
                agentLoopPort
                    .execute(
                        initialMessages = initialMessages,
                        config = config,
                        sessionContext = sessionContext,
                        host = host,
                    ).collect { event ->
                        when (event) {
                            is AgentLoopEvent.TurnStarted -> {
                                sessionTurnIndex.set(event.index)
                                send(InferenceEvent.AnswerStreamBoundary(modelType))
                            }
                            is AgentLoopEvent.TextToken -> {
                                val text =
                                    if (modelTurnInProgress.get()) {
                                        event.text
                                    } else {
                                        HarnessOutputSanitizer.sanitize(event.text)
                                    }
                                assistantText.append(text)
                                send(InferenceEvent.PartialResponse(text, modelType))
                            }
                            is AgentLoopEvent.ThinkingToken -> send(InferenceEvent.Thinking(event.text, modelType))
                            is AgentLoopEvent.ToolCallExecuted -> {}
                            is AgentLoopEvent.TurnCompleted -> {}
                            is AgentLoopEvent.CompactionApplied ->
                                send(
                                    InferenceEvent.CompactionApplied(
                                        tier = event.tier,
                                        tokensBefore = event.tokensBefore,
                                        tokensAfter = event.tokensAfter,
                                        modelType = modelType,
                                        trigger = event.trigger,
                                    ),
                                )
                            is AgentLoopEvent.ToolRepaired ->
                                send(InferenceEvent.ToolRepaired(event.originalName, event.resolvedName, event.confidence, modelType))
                            is AgentLoopEvent.KvCacheInvalidated -> {
                                inner.clearAppendOnlyOnRustCompactionBoundary()
                                loggingPort.info(TAG, "KV cache invalidated reason=${event.reason}")
                            }
                            is AgentLoopEvent.PreCompact ->
                                send(InferenceEvent.PreCompact(event.trigger, modelType)).also {
                                    loggingPort.debug(TAG, "pre_compact trigger=${event.trigger}")
                                }
                            is AgentLoopEvent.CompactionBoundaryApplied -> {
                                inner.clearAppendOnlyOnRustCompactionBoundary(event.revisionAfter)
                                lastSeenRevision = event.revisionAfter
                                loggingPort.debug(
                                    TAG,
                                    "append_only cleared on destructive compaction revision=${event.revisionAfter}",
                                )
                            }
                            is AgentLoopEvent.PostCompact -> {
                                if (event.transcriptRevisionAfter > lastSeenRevision) {
                                    lastSeenRevision = event.transcriptRevisionAfter
                                }
                                send(
                                    InferenceEvent.PostCompact(
                                        trigger = event.trigger,
                                        summaryRef = event.summaryRef,
                                        historyRef = event.historyRef,
                                        modelType = modelType,
                                    ),
                                )
                                loggingPort.debug(
                                    TAG,
                                    "post_compact trigger=${event.trigger} historyRef=${event.historyRef} " +
                                        "transcriptRevisionAfter=${event.transcriptRevisionAfter}",
                                )
                            }
                            is AgentLoopEvent.Finished -> {
                                telemetryEventPort.emitInferenceExecutionOutcome(
                                    startedAtMs = startedAtMs,
                                    provider = provider,
                                    modelId = modelType.name,
                                    success = true,
                                    baseUrl = baseUrl,
                                    loggingPort = loggingPort,
                                )
                                options.userMessageId?.let { userMessageId ->
                                    committedInferencePrompts.commit(
                                        userMessageId = userMessageId,
                                        content = userContent,
                                    )
                                }
                                val completedTranscript =
                                    latestProviderTranscript.takeIf { it.isNotEmpty() }
                                        ?: buildFallbackTranscript(userContent, assistantText.toString())
                                options.chatId?.let { chatId ->
                                    committedInferenceTranscripts.commit(
                                        chatId = chatId,
                                        messages = completedTranscript,
                                    )
                                }
                                conversationHistory.clear()
                                conversationHistory.addAll(completedTranscript)
                                latestProviderTranscript = emptyList()
                                if (closeConversation) closeSession()
                                send(InferenceEvent.Finished(modelType))
                            }
                            is AgentLoopEvent.ModelApiRetryScheduled -> {
                                assistantText.clear()
                                send(
                                    InferenceEvent.ModelApiRetryScheduled(
                                        attempt = event.attempt,
                                        maxAttempts = event.maxAttempts,
                                        delayMs = event.delayMs,
                                        reason = event.reason,
                                        modelType = modelType,
                                    ),
                                )
                            }
                            is AgentLoopEvent.Failed -> {
                                telemetryEventPort.emitInferenceExecutionOutcome(
                                    startedAtMs = startedAtMs,
                                    provider = provider,
                                    modelId = modelType.name,
                                    success = false,
                                    severity = TelemetrySeverity.WARNING,
                                    errorMessage = event.message,
                                    baseUrl = baseUrl,
                                    loggingPort = loggingPort,
                                )
                                send(InferenceEvent.Error(Exception("Agent loop failed: ${event.message}"), modelType))
                            }
                        }
                    }
            } catch (e: CancellationException) {
                loggingPort.debug(TAG, "sendPrompt cancelled provider=$provider")
                send(InferenceEvent.Finished(modelType))
                throw e
            } catch (e: Exception) {
                send(InferenceEvent.Error(e, modelType))
            }
        }.flowOn(Dispatchers.IO)

    override suspend fun completeSingleTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        options: GenerationOptions,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): AgentModelTurnResult =
        inner.completeSingleTurn(
            sessionMessages = sessionMessages,
            systemPrompt = systemPrompt,
            contextSidecars = contextSidecars,
            availableTools = availableTools,
            allowToolCall = allowToolCall,
            onTextToken = onTextToken,
            onThinkingToken = onThinkingToken,
            options = options,
            onLifecycleEvent = onLifecycleEvent,
        )

    override suspend fun setHistory(messages: List<ChatMessage>) {
        conversationHistory.clear()
        conversationHistory.addAll(messages)
        latestProviderTranscript = emptyList()
        lastSeenRevision = 0L
        hasBeenOfflineInSession = false
        inner.setHistory(messages)
    }

    override suspend fun closeSession() {
        conversationHistory.clear()
        latestProviderTranscript = emptyList()
        lastSeenRevision = 0L
        hasBeenOfflineInSession = false
        inner.closeSession()
    }

    private fun buildHistory(chatId: ChatId?): List<ChatMessage> =
        chatId
            ?.let(committedInferenceTranscripts::get)
            ?.takeIf { it.isNotEmpty() }
            ?: conversationHistory.toList()

    private fun buildProviderTranscript(
        sessionMessages: List<AgentLoopMessage>,
        result: AgentModelTurnResult,
    ): List<ChatMessage> =
        buildList {
            sessionMessages.forEach { message ->
                if (!message.isEngineInternalSidecar()) {
                    add(message.toChatMessage())
                }
            }
            result.toAssistantChatMessageOrNull()?.let(::add)
        }

    private fun AgentLoopMessage.isEngineInternalSidecar(): Boolean =
        EngineInternalMessageMapper.isExcludedFromCommittedProviderTranscript(this)

    private fun buildFallbackTranscript(
        userContent: String,
        assistantContent: String,
    ): List<ChatMessage> =
        buildList {
            add(ChatMessage(Role.USER, userContent))
            assistantContent.takeIf { it.isNotBlank() }?.let { text ->
                add(ChatMessage(Role.ASSISTANT, text))
            }
        }

    private fun AgentModelTurnResult.toAssistantChatMessageOrNull(): ChatMessage? {
        val assistantContent = assistantText.orEmpty()
        if (assistantContent.isBlank() && toolCalls.isEmpty() && providerReasoningContent.isNullOrBlank()) {
            return null
        }
        return ChatMessage(
            role = Role.ASSISTANT,
            content = assistantContent,
            metadataJson = buildAssistantMetadataJson(this),
        )
    }

    private fun buildAssistantMetadataJson(result: AgentModelTurnResult): String {
        val hasProviderReasoning = !result.providerReasoningContent.isNullOrBlank()
        if (!hasProviderReasoning && result.toolCalls.isEmpty()) {
            return "null"
        }
        return buildJsonObject {
            result.providerReasoningContent?.takeIf { it.isNotBlank() }?.let { reasoningContent ->
                put(
                    "provider_reasoning",
                    buildJsonObject {
                        put("reasoning_content", reasoningContent)
                    },
                )
            }
            if (result.toolCalls.isNotEmpty()) {
                put(
                    "raw_tool_calls",
                    buildJsonArray {
                        result.toolCalls.forEach { call ->
                            add(
                                buildJsonObject {
                                    call.id?.let { put("id", it) }
                                    put("name", call.name)
                                    put("arguments_json", call.argumentsJson)
                                },
                            )
                        }
                    },
                )
            }
        }.toString()
    }

    private suspend fun resolveUtilitySummarizerCapability(): Boolean =
        provider == "LLAMA" &&
            compactionSummarizer.isModelInstalled() &&
            deviceMemoryProbe.hasHeadroom(
                UtilityOnnxRuntimeRequirements.requiredHeadroomBytes(chatModelLoaded = true),
            )

    private suspend fun shouldUseUtilityCompactionSummarizer(): Boolean = resolveUtilitySummarizerCapability()

    private suspend fun runHostedCompactionSummary(
        messages: List<ChatMessage>,
        request: AgentSummaryRequest,
    ): String? {
        val summaryModelType =
            resolveCompactionSummaryModel.invoke(
                activeTurnModelType = modelType,
                messagesToSummarize = messages,
            )
        loggingPort.debug(
            TAG,
            "compaction_summary lane=hosted provider=$provider activeTurn=$modelType " +
                "selectedModel=$summaryModelType messageCount=${messages.size} " +
                "trigger=${request.trigger.name}",
        )
        return inferenceFactoryProvider.get().withInferenceService(summaryModelType) { summaryService ->
            rollingSummarizer.summarizeAgentRequest(
                messages = messages,
                service = summaryService,
                instruction = request.instruction,
                focusInstruction = request.focusInstruction,
                historyRef = request.historyRef,
                stateLedgerSnapshotJson = request.stateLedgerSnapshotJson,
                trigger = request.trigger,
            )
        }
    }

    private fun buildAgentLoopConfig(
        options: GenerationOptions,
        summarizationAllowed: Boolean,
    ): AgentLoopConfig =
        AgentLoopConfig(
            agent =
                AgentLoopAgentConfig(
                    // Each tool round consumes one model request; 2 allowed only a single
                    // tool round before tools were force-blocked, which made multi-step
                    // tool turns end in the tools-blocked fallback message.
                    maxModelRequestsPerTurn = 6u,
                    enableLoopHooks = true,
                    enablePendingWorkGuard = true,
                ),
            capabilities =
                when (provider) {
                    "LLAMA" -> {
                        val contextWindow = options.contextWindow ?: DEFAULT_CONTEXT_WINDOW
                        AgentLoopSessionCapabilities(
                            summarizationAllowed = summarizationAllowed,
                            kvFixed = true,
                            contextPolicyTier =
                                if (contextWindow < ContextWindowPlanner.LOCAL_FIXED_KV_CONTEXT_THRESHOLD) {
                                    AgentLoopContextPolicyTier.SMALL_CONTEXT
                                } else {
                                    AgentLoopContextPolicyTier.FIXED_KV
                                },
                            toolSchemaDeferralSupported = true,
                            historyRewriteSupported = true,
                            lifecycleHooksSupported = true,
                        )
                    }
                    else ->
                        AgentLoopSessionCapabilities(
                            contextPolicyTier =
                                if ((options.contextWindow ?: DEFAULT_CONTEXT_WINDOW) >= HIGH_CONTEXT_WINDOW_THRESHOLD) {
                                    AgentLoopContextPolicyTier.HIGH_CONTEXT
                                } else {
                                    AgentLoopContextPolicyTier.HOSTED_MUTABLE
                                },
                            toolSchemaDeferralSupported = true,
                            fileBackedContextSupported = true,
                            promptCacheSupported = true,
                            lifecycleHooksSupported = true,
                        )
                },
            io =
                AgentLoopSessionIoParams(
                    provider = provider,
                    contextWindowTokens = (options.contextWindow ?: DEFAULT_CONTEXT_WINDOW).toUInt(),
                    toolsSchemaJson = serializeToolsSchema(options.activeTools),
                    toolCatalogJson =
                        com.browntowndev.enclave.domain.model.inference.AgentLoopToolCatalogJson
                            .jsonForCatalog(options.toolCatalog),
                    toolSchemaRegistryJson = serializeFullRegistry(options.toolCatalog),
                    systemPrompt = options.systemPrompt ?: "",
                ),
        )

    private fun serializeFullRegistry(catalog: List<com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry>): String {
        if (catalog.isEmpty()) return "[]"
        val array =
            buildJsonArray {
                catalog.forEach { entry ->
                    val def = ToolDefinition.fromName(entry.name)
                    add(
                        buildJsonObject {
                            put("name", entry.name)
                            put("description", entry.description)
                            if (def != null) {
                                put("parameters", def.schema.toJsonObject())
                            }
                        },
                    )
                }
            }
        return Json.encodeToString(
            kotlinx.serialization.json.JsonArray
                .serializer(),
            array,
        )
    }

    private fun serializeToolsSchema(tools: List<ToolDefinition>): String {
        if (tools.isEmpty()) return "[]"
        val array =
            buildJsonArray {
                tools.forEach { tool ->
                    add(
                        buildJsonObject {
                            put("name", tool.name)
                            put("description", tool.description)
                        },
                    )
                }
            }
        return Json.encodeToString(
            kotlinx.serialization.json.JsonArray
                .serializer(),
            array,
        )
    }

    /** Full eligible tool set for mapping Rust-emitted active names back to [ToolDefinition]. */
    private fun toolDefinitionLookupPool(options: GenerationOptions): List<ToolDefinition> {
        val byName = LinkedHashMap<String, ToolDefinition>()
        options.toolCatalog.forEach { entry ->
            ToolDefinition.fromName(entry.name)?.let { byName[it.name] = it }
        }
        options.activeTools.forEach { byName[it.name] = it }
        return byName.values.toList()
    }

    /**
     * Session append-only wire registry: preload ∪ tools activated via [tool_discovery_tool] this prompt.
     */
    private fun wireToolsForRequest(
        options: GenerationOptions,
        toolContextIndexJson: String?,
    ): List<ToolDefinition> {
        if (toolContextIndexJson != null && toolNamesFromContextIndex(toolContextIndexJson) == null) {
            return emptyList()
        }
        val poolByName = toolDefinitionLookupPool(options).associateBy { it.name }
        return toolActivationRegistry.orderedActiveNames().sorted().mapNotNull { poolByName[it] }
    }

    private fun toolNamesFromContextIndex(toolContextIndexJson: String): List<String>? =
        runCatching {
            Json
                .parseToJsonElement(toolContextIndexJson)
                .jsonObject["advertised_tools"]
                ?.jsonArray
                ?.mapNotNull { element ->
                    when {
                        element is JsonPrimitive -> element.contentOrNull
                        else -> element.jsonObject["name"]?.jsonPrimitive?.contentOrNull
                    }
                }
        }.getOrNull()

    private suspend fun executeToolsWithTaintGuard(
        calls: List<AgentToolCall>,
        options: GenerationOptions,
        taintTracker: AgentTurnTaintTracker,
    ): List<AgentToolResult> {
        val batchReadsVault = calls.any { it.name in AgentTurnTaintTracker.PRIVATE_VAULT_TOOLS }
        if (!taintTracker.hasPrivateVaultRead && !batchReadsVault) {
            val results =
                coroutineScope {
                    calls
                        .map { call ->
                            async(Dispatchers.IO) { executeOneTool(call, options) }
                        }.awaitAll()
                }
            calls.zip(results).forEach { (call, result) ->
                if (!result.softFailure) {
                    taintTracker.recordToolCompleted(call.name)
                }
            }
            applyHintActivationsFromToolResults(results, options)
            return results
        }

        val indexedCalls = calls.withIndex().toList()
        val (outboundCalls, nonOutboundCalls) =
            indexedCalls.partition { (_, call) -> taintTracker.isOutboundTool(call.name) }
        val resultsByIndex = arrayOfNulls<AgentToolResult>(calls.size)

        coroutineScope {
            nonOutboundCalls
                .map { (index, call) ->
                    async(Dispatchers.IO) {
                        val result = executeOneTool(call, options)
                        if (!result.softFailure) {
                            taintTracker.recordToolCompleted(call.name)
                        }
                        index to result
                    }
                }.awaitAll()
                .forEach { (index, result) -> resultsByIndex[index] = result }
        }

        for ((index, call) in outboundCalls) {
            val result =
                if (taintTracker.requiresOutboundConfirmation(call.name)) {
                    val approved = outboundToolConfirmationPort.requestConfirmation(options.chatId, call.name)
                    if (!approved) {
                        loggingPort.warning(TAG, "Blocked tainted outbound tool call tool=${call.name}")
                        AgentToolResult(
                            callId = call.callId,
                            resultJson = OUTBOUND_TOOL_BLOCKED_JSON,
                            truncated = false,
                            softFailure = true,
                        )
                    } else {
                        executeOneTool(call, options)
                    }
                } else {
                    executeOneTool(call, options)
                }
            if (!result.softFailure) {
                taintTracker.recordToolCompleted(call.name)
            }
            resultsByIndex[index] = result
        }

        val results = resultsByIndex.mapIndexed { index, result -> requireNotNull(result) { "Missing tool result at $index" } }
        applyHintActivationsFromToolResults(results, options)
        return results
    }

    private suspend fun executeOneTool(
        call: AgentToolCall,
        options: GenerationOptions,
    ): AgentToolResult {
        if (call.name == ToolDefinition.SEARCH_TOOLS.name) {
            return handleToolSearchCall(call, options)
        }
        if (call.name == ToolDefinition.READ_CONTEXT_REFERENCE.name) {
            toolActivationRegistry.applySearchActivations(
                activatedNames = listOf(ToolDefinition.READ_CONTEXT_REFERENCE.name),
                chatId = options.chatId,
            )
            return handleReadContextReference(call)
        }
        if (call.name in INTERNET_DEPENDENT_TOOL_NAMES && !deviceEnvironmentRepository.isNetworkAvailable()) {
            return AgentToolResult(
                callId = call.callId,
                resultJson =
                    "{\"error\":\"network_unavailable\"," +
                        "\"message\":\"No internet access. Web search and X tools are currently disabled.\"}",
                truncated = false,
                softFailure = true,
            )
        }
        return try {
            val request =
                ToolCallRequest(
                    toolName = call.name,
                    argumentsJson = call.argumentsJson,
                    provider = provider,
                    modelType = modelType,
                    modelId = options.modelId ?: modelType.name,
                    chatId = options.chatId,
                    userMessageId = options.userMessageId,
                    assistantMessageId = options.assistantMessageId,
                )
            loggingPort.info(
                TAG,
                "Executing tool call: name=${call.name} callId=${call.callId} argsChars=${call.argumentsJson.length}",
            )
            val result = toolExecutor.execute(request)
            loggingPort.info(
                TAG,
                "Tool call completed: name=${call.name} callId=${call.callId} resultChars=${result.resultJson.length}",
            )
            AgentToolResult(
                callId = call.callId,
                resultJson = result.resultJson,
                truncated = false,
                softFailure = false,
                activatedToolNames = artifactCompanionActivations(call.name, result.resultJson),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            loggingPort.error(TAG, "tool execution threw tool=${call.name} callId=${call.callId}", t)
            AgentToolResult(
                callId = call.callId,
                resultJson = errorJson(call, t),
                truncated = false,
                softFailure = true,
            )
        }
    }

    /**
     * Successful [ToolDefinition.START_ARTIFACT] must unlock the append/search trio so the next
     * provider turn registers [ToolDefinition.APPEND_BLOCKS] on the wire (Rust merges
     * [AgentToolResult.activatedToolNames] into its active set as well).
     */
    private fun artifactCompanionActivations(
        toolName: String,
        resultJson: String,
    ): List<String> {
        if (toolName != ToolDefinition.START_ARTIFACT.name) return emptyList()
        val status =
            runCatching {
                Json.parseToJsonElement(resultJson).jsonObject["status"]?.jsonPrimitive?.content
            }.getOrNull()
        if (status != "success") return emptyList()
        return listOf(
            ToolDefinition.APPEND_BLOCKS.name,
            ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
        )
    }

    private fun applyHintActivationsFromToolResults(
        results: List<AgentToolResult>,
        options: GenerationOptions,
    ) {
        val hinted =
            RetrievalHintActivation.toolsFromToolResults(results) +
                results.flatMap { it.activatedToolNames }
        toolActivationRegistry.applySearchActivations(
            activatedNames = hinted,
            chatId = options.chatId,
        )
    }

    private suspend fun handleToolSearchCall(
        call: AgentToolCall,
        options: GenerationOptions,
    ): AgentToolResult {
        val searchCatalog =
            options.toolCatalog.ifEmpty {
                toolDefinitionLookupPool(options).map { it.catalogEntry() }
            }
        val resolution =
            searchToolsHostCoordinator.executeFromArguments(
                argumentsJson = call.argumentsJson,
                toolCatalog = searchCatalog,
                activationRegistry = toolActivationRegistry,
                providedIndex = options.toolSearchIndex,
                strategy = options.toolCallStrategy,
                chatId = options.chatId,
            )
        return AgentToolResult(
            callId = call.callId,
            resultJson = resolution.resultJson,
            truncated = false,
            softFailure = false,
            activatedToolNames = resolution.activatedToolNames,
        )
    }

    private suspend fun handleReadContextReference(call: AgentToolCall): AgentToolResult {
        val referenceId =
            runCatching {
                Json
                    .parseToJsonElement(call.argumentsJson)
                    .jsonObject["reference_id"]
                    ?.jsonPrimitive
                    ?.content
            }.getOrNull()
                ?: return AgentToolResult(
                    callId = call.callId,
                    resultJson = CONTEXT_REFERENCE_NOT_FOUND_JSON,
                    truncated = false,
                    softFailure = true,
                )
        return try {
            val content = agentLoopPort.readContextReference(referenceId)
            AgentToolResult(
                callId = call.callId,
                resultJson = content,
                truncated = false,
                softFailure = false,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("SwallowedException") e: ContextReferenceNotFoundException) {
            loggingPort.debug(TAG, "read_context_reference missing id=$referenceId")
            return AgentToolResult(
                callId = call.callId,
                resultJson = CONTEXT_REFERENCE_NOT_FOUND_JSON,
                truncated = false,
                softFailure = true,
            )
        } catch (t: Throwable) {
            loggingPort.error(TAG, "read_context_reference failed id=$referenceId", t)
            AgentToolResult(
                callId = call.callId,
                resultJson = errorJson(call, t),
                truncated = false,
                softFailure = true,
            )
        }
    }

    private fun buildSessionContext(options: GenerationOptions): Map<String, String> =
        buildMap {
            options.chatId?.value?.let { put("chat_id", it) }
            options.userMessageId?.value?.let { put("user_message_id", it) }
            options.assistantMessageId?.value?.let { put("assistant_message_id", it) }
            if (options.includedFiles.isNotEmpty()) {
                put(
                    "included_files",
                    buildJsonArray {
                        options.includedFiles.forEach { file ->
                            add(
                                buildJsonObject {
                                    put("path", file.path)
                                    put("token_estimate", file.tokenEstimate.toInt())
                                    put("content", file.content)
                                },
                            )
                        }
                    }.toString(),
                )
            }
        }

    private suspend fun buildContextSidecars(
        contextReferences: List<AgentContextReference>,
        stateLedgerJson: String?,
        toolContextIndexJson: String?,
        fileContextIndexJson: String?,
        @Suppress("UNUSED_PARAMETER") cacheHints: List<String>,
    ): String? {
        val compactLedger = stateLedgerJson?.let(ContextSidecarCompaction::compactStateLedgerJson)
        val compactToolIndex =
            toolContextIndexJson
                ?.let(ContextSidecarCompaction::compactToolContextIndexJson)
                ?.takeUnless { usesNativeToolCalling() && ContextSidecarCompaction.shouldOmitToolContextIndexFromWire(it) }
        val compactFileIndex =
            fileContextIndexJson?.let(ContextSidecarCompaction::compactFileContextIndexJson)

        val isNetworkAvailable = deviceEnvironmentRepository.isNetworkAvailable()
        val networkStatus =
            if (isNetworkAvailable) {
                if (hasBeenOfflineInSession) {
                    "Internet status: Online. Search and X tools are now re-enabled. You may use them if needed."
                } else {
                    ""
                }
            } else {
                hasBeenOfflineInSession = true
                "Internet status: Offline. The following tools are currently disabled due to no internet access: " +
                    "web_search, web_extract, search_x_recent, x_get_thread, x_trending, " +
                    "x_user_tweets, x_mention_search. Do not attempt to use them."
            }

        val jsonSidecars =
            listOfNotNull(compactLedger, compactToolIndex, compactFileIndex)
                .filterNot(::isEmptyJsonSidecarBlob)
        val isAllEmpty = contextReferences.isEmpty() && jsonSidecars.isEmpty()
        if (isAllEmpty && networkStatus.isBlank()) {
            return null
        }

        return buildString {
            appendLine(CONTEXT_REFERENCE_POLICY_PREAMBLE)
            if (networkStatus.isNotBlank()) {
                appendLine(networkStatus)
            }
            if (contextReferences.isNotEmpty()) {
                appendLine("References:")
                contextReferences.forEach { reference ->
                    append(formatContextReferenceLine(reference))
                }
            }
            compactLedger?.takeUnless(::isEmptyJsonSidecarBlob)?.let { appendLine("State ledger JSON: $it") }
            compactToolIndex?.takeUnless(::isEmptyJsonSidecarBlob)?.let { appendLine("Tool context index JSON: $it") }
            compactFileIndex?.takeUnless(::isEmptyJsonSidecarBlob)?.let { appendLine("File context index JSON: $it") }
        }.trimEnd()
    }

    private fun logCacheHintsIfPresent(cacheHints: List<String>) {
        if (cacheHints.isEmpty()) return
        loggingPort.debug(
            tag = "PROMPT_CACHE",
            message = cacheHints.joinToString(),
        )
    }

    private fun isEmptyJsonSidecarBlob(compacted: String): Boolean =
        runCatching {
            when (val element = Json.parseToJsonElement(compacted)) {
                is JsonObject -> element.isEmpty()
                is JsonArray -> element.isEmpty()
                else -> false
            }
        }.getOrElse { false }

    private fun usesNativeToolCalling(): Boolean = provider != "LLAMA"

    private fun buildUserContent(
        prompt: String,
        options: GenerationOptions,
    ): String =
        InferencePromptContentBuilder.buildUserContent(
            prompt = prompt,
            volatileTurnContext =
                if (deliverPreRetrievalAsOpenAiSidecar()) {
                    null
                } else {
                    options.volatileTurnContext
                },
        )

    private fun deliverPreRetrievalAsOpenAiSidecar(): Boolean =
        when (provider.uppercase()) {
            ApiProvider.OPENAI.name,
            ApiProvider.XAI.name,
            "OPENROUTER",
            -> true
            else -> false
        }

    private fun AgentLoopMessage.toChatMessage(): ChatMessage =
        ChatMessage(
            role = role,
            content = content,
            metadataJson = metadataJson,
        )

    private fun formatContextReferenceLine(reference: AgentContextReference): String =
        buildString {
            appendLine(
                "- [${reference.kind}] ${reference.id} (${reference.byteLen}b): ${reference.title}",
            )
            appendLine("""  preview: "${reference.preview}"""")
            appendLine("  ${reference.retrievalHint}")
        }

    private fun errorJson(
        call: AgentToolCall,
        throwable: Throwable,
    ): String =
        buildJsonObject {
            put("error", "tool_execution_failed")
            put("tool", call.name)
            put("exception", throwable::class.java.simpleName)
            put("message", throwable.message ?: "Unknown error")
        }.toString()

    private suspend fun emitToolSideEffects(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
        options: GenerationOptions,
        emit: suspend (InferenceEvent) -> Unit,
    ) {
        if (toolName == ToolDefinition.WEB_SEARCH.name || toolName == ToolDefinition.X_SEARCH.name) {
            val assistantMessageId = options.assistantMessageId ?: return
            val sources = WebSearchResultParser.parse(assistantMessageId, resultJson)
            if (sources.isNotEmpty()) {
                emit(InferenceEvent.WebSearchResults(sources, modelType))
            }
        }

        if (toolName == ToolDefinition.APPEND_BLOCKS.name) {
            AppendBlocksToolResultParser.parseCompleteArtifact(resultJson)?.let { complete ->
                val artifactId =
                    runCatching {
                        val args = Json.parseToJsonElement(argumentsJson).jsonObject
                        args["artifactId"]?.jsonPrimitive?.content
                            ?: args["artifact_id"]?.jsonPrimitive?.content
                    }.getOrNull() ?: return@let
                emit(
                    InferenceEvent.Artifacts(
                        artifacts =
                            listOf(
                                ArtifactGenerationRequest(
                                    artifactId = artifactId,
                                    title = complete.title,
                                    content = complete.documentJson,
                                ),
                            ),
                        modelType = modelType,
                    ),
                )
            }
        }

        if (toolName == ToolDefinition.GENERATE_IMAGE.name ||
            toolName == ToolDefinition.GENERATE_VIDEO.name ||
            toolName == ToolDefinition.GENERATE_MUSIC.name
        ) {
            val mediaResult = MediaResultParser.parse(resultJson)
            if (mediaResult.uris.isNotEmpty()) {
                emit(
                    InferenceEvent.Media(
                        mediaUris = mediaResult.uris,
                        mediaIds = mediaResult.ids,
                        mediaTypes = mediaResult.types,
                        prompts = mediaResult.prompts,
                        modelType = modelType,
                    ),
                )
            }
        }
    }
}

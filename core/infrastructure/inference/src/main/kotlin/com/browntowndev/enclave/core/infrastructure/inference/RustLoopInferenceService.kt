package com.browntowndev.enclave.core.infrastructure.inference
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity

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
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionCapabilities
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionIoParams
import com.browntowndev.enclave.domain.model.inference.AgentLoopToolSchemaEntry
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentSummaryRequest
import com.browntowndev.enclave.domain.model.inference.AgentSummaryResult
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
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
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.NoopCacSessionLifecyclePort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.port.repository.NoopDeviceEnvironmentRepository
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.domain.util.ContextWindowPlanner
import com.browntowndev.enclave.domain.util.HarnessOutputSanitizer
import com.browntowndev.enclave.application.usecase.chat.InferencePromptContentBuilder
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopMonotonicToolActivationPort
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.clearAppendOnlyOnRustCompactionBoundary
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.resetAppendOnlyForNewPrompt
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.emitInferenceExecutionOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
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
    private val searchToolsHostCoordinator: SearchToolsHostCoordinator,
    private val monotonicToolActivation: MonotonicToolActivationPort = NoopMonotonicToolActivationPort,
    private val outboundToolConfirmationPort: OutboundToolConfirmationPort = DenyOutboundToolConfirmationPort,
    private val cacSessionLifecycle: CacSessionLifecyclePort = NoopCacSessionLifecyclePort,
) : RustCompatibleInferenceService {
    override val baseUrl: String?
        get() = inner.baseUrl

    private val cacCodingToolGate = CacCodingToolGate(cacSessionLifecycle, outboundToolConfirmationPort, loggingPort)
    private var activeChatId: ChatId? = null
    private val conversationHistory = mutableListOf<ChatMessage>()
    private val toolActivationRegistry = ToolSessionActivationRegistry(monotonicToolActivation)
    private var lastSeenRevision = 0L
    private var latestProviderTranscript: List<ChatMessage> = emptyList()
    private var hasBeenOfflineInSession = false

    private val transcriptBuilder =
        RustLoopTranscriptBuilder(committedInferenceTranscripts, conversationHistory)
    private val compactionSummarizerDelegate =
        RustLoopCompactionSummarizer(
            provider = provider,
            modelType = modelType,
            loggingPort = loggingPort,
            compactionSummarizer = compactionSummarizer,
            deviceMemoryProbe = deviceMemoryProbe,
            inferenceFactoryProvider = inferenceFactoryProvider,
            rollingSummarizer = rollingSummarizer,
            resolveCompactionSummaryModel = resolveCompactionSummaryModel,
        )
    private val rustLoopToolExecutor =
        RustLoopToolExecutor(
            toolExecutor = toolExecutor,
            loggingPort = loggingPort,
            provider = provider,
            modelType = modelType,
            toolActivationRegistry = toolActivationRegistry,
            searchToolsHostCoordinator = searchToolsHostCoordinator,
            deviceEnvironmentRepository = deviceEnvironmentRepository,
            agentLoopPort = agentLoopPort,
            cacCodingToolGate = cacCodingToolGate,
            outboundToolConfirmationPort = outboundToolConfirmationPort,
            toolDefinitionLookupPool = { options -> toolDefinitionLookupPool(options) },
        )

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
                activeChatId = options.chatId
                toolActivationRegistry.seedTurn(options.activeTools.map { it.name })
                val taintTracker = AgentTurnTaintTracker()
                if (options.hasUntrustedContext || options.includedFiles.isNotEmpty() || prompt.contains("File attached:")) {
                    taintTracker.markUntrustedExternalContent()
                }
                val history = transcriptBuilder.buildHistory(options.chatId)
                val userContent = buildUserContent(prompt, options)
                val initialMessages = history + listOf(ChatMessage(Role.USER, userContent))
                val config = buildAgentLoopConfig(options, compactionSummarizerDelegate.resolveUtilitySummarizerCapability())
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
                            activeToolNames: List<String>,
                            allowToolCall: Boolean,
                            contextReferenceIds: List<String>,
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
                                                contextReferenceIds = contextReferenceIds,
                                            ),
                                        availableTools =
                                            wireToolsForRequest(
                                                options = options,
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
                                        onLifecycleEvent = { event -> send(event) },
                                    )
                                } finally {
                                    val trailingHarnessText = harnessOutputBuffer.flush()
                                    if (trailingHarnessText.isNotEmpty()) {
                                        onTextToken(trailingHarnessText)
                                    }
                                    modelTurnInProgress.set(false)
                                }
                            latestProviderTranscript = transcriptBuilder.buildProviderTranscript(sessionMessages, result)
                            result.telemetry?.let { telemetry ->
                                send(InferenceEvent.TelemetryCaptured(telemetry, modelType))
                            }
                            telemetrySequenceIndex++
                            return result
                        }

                        override suspend fun executeTools(calls: List<AgentToolCall>): List<AgentToolResult> =
                            rustLoopToolExecutor.executeToolsWithTaintGuard(calls, options, taintTracker)

                        override suspend fun onToolResult(
                            toolName: String,
                            argumentsJson: String,
                            resultJson: String,
                        ) {
                            rustLoopToolExecutor.emitToolSideEffects(toolName, argumentsJson, resultJson, options) { send(it) }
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
                                when {
                                    provider == "LLAMA" && compactionSummarizerDelegate.shouldUseUtilityCompactionSummarizer() -> {
                                        loggingPort.debug(
                                            TAG,
                                            "compaction_summary lane=utility_onnx messageCount=${messages.size} " +
                                                "trigger=${request.trigger.name}",
                                        )
                                        compactionSummarizer.summarize(prompt)
                                    }
                                    provider != "LLAMA" ->
                                        compactionSummarizerDelegate.runHostedCompactionSummary(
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
                                        ?: transcriptBuilder.buildFallbackTranscript(userContent, assistantText.toString())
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
                activeChatId?.let { cacCodingToolGate.onTerminalError(it) }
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
        activeChatId?.let { cacCodingToolGate.onChatEnd(it) }
        activeChatId = null
        conversationHistory.clear()
        latestProviderTranscript = emptyList()
        lastSeenRevision = 0L
        hasBeenOfflineInSession = false
        inner.closeSession()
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
                    toolSchemas =
                        options.activeTools.map { tool ->
                            AgentLoopToolSchemaEntry(name = tool.name, description = tool.description, reproducible = tool.reproducible)
                        },
                    toolCatalogNames = options.toolCatalog.map { it.name },
                    systemPrompt = options.systemPrompt ?: "",
                ),
        )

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
        activeToolNames: List<String>,
    ): List<ToolDefinition> {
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

    private fun buildSessionContext(options: GenerationOptions): AgentLoopSessionContext =
        AgentLoopSessionContext(
            chatId = options.chatId?.value,
            userMessageId = options.userMessageId?.value,
            assistantMessageId = options.assistantMessageId?.value,
            includedFiles = options.includedFiles,
        )

    private suspend fun buildContextSidecars(
        contextReferenceIds: List<String>,
    ): String? {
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

        if (contextReferenceIds.isEmpty() && networkStatus.isBlank()) {
            return null
        }

        return buildString {
            appendLine(CONTEXT_REFERENCE_POLICY_PREAMBLE)
            if (networkStatus.isNotBlank()) {
                appendLine(networkStatus)
            }
            if (contextReferenceIds.isNotEmpty()) {
                appendLine("References:")
                contextReferenceIds.forEach { referenceId ->
                    appendLine("- $referenceId (fetch exact content with read_context_reference)")
                }
            }
        }.trimEnd()
    }

    private fun logCacheHintsIfPresent(cacheHints: List<String>) {
        if (cacheHints.isEmpty()) return
        loggingPort.debug(
            tag = "PROMPT_CACHE",
            message = cacheHints.joinToString(),
        )
    }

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

}

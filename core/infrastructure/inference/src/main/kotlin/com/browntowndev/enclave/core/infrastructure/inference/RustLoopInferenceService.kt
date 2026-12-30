package com.browntowndev.enclave.core.infrastructure.inference
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.CommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.clearAppendOnlyOnRustCompactionBoundary
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.emitInferenceExecutionOutcome
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.inferenceFailureErrorType
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.sanitizeTelemetryProvider
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.inference.AgentLoopAgentConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopContextPolicyTier
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionCapabilities
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionIoParams
import com.browntowndev.enclave.domain.model.inference.AgentLoopToolSchemaEntry
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.util.ContextWindowPlanner
import com.browntowndev.enclave.domain.util.HarnessOutputSanitizer
import com.browntowndev.enclave.domain.util.InferencePromptContentBuilder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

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
// ENC-943 (LongParameterList, 19 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
// ENC-943 (LargeClass, 470 lines): Large cohesive implementation/facade over delegated logic; grouping rejected: splitting would scatter one lifecycle across classes.
// ENC-943 (TooManyFunctions, 17 functions): Cohesive component surface; delegates own the internal logic; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("LongParameterList", "LargeClass", "TooManyFunctions")
class RustLoopInferenceService(
    private val inner: RustCompatibleInferenceService,
    private val agentLoopPort: AgentLoopPort,
    private val toolExecutor: ToolExecutorPort,
    private val provider: String,
    private val modelType: ModelType,
    private val inferenceFactoryProvider: Provider<InferenceFactoryPort>,
    private val rollingSummarizer: RollingSummarizer,
    private val resolveCompactionSummaryModel: ResolveCompactionSummaryModelUseCase,
    private val compactionSummarizer: CompactionSummarizerPort,
    private val deviceMemoryProbe: DeviceMemoryProbePort,
    private val committedInferencePrompts: CommittedInferencePromptPort,
    private val committedInferenceTranscripts: CommittedInferenceTranscriptPort,
    private val deviceEnvironmentRepository: DeviceEnvironmentPort,
    private val searchToolsHostCoordinator: SearchToolsHostCoordinator,
    private val monotonicToolActivation: MonotonicToolActivationPort,
    private val outboundToolConfirmationPort: OutboundToolConfirmationPort,
    private val cacCodingGateWiring: CacCodingGateWiring,
    private val telemetry: Telemetry,
    private val turnSessionRegistry: TurnSessionRegistry? = null,
) : RustCompatibleInferenceService {
    override val baseUrl: String?
        get() = inner.baseUrl

    private val cacCodingToolGate =
        CacCodingToolGate(
            cacCodingGateWiring.lifecycle,
            outboundToolConfirmationPort,
            cacCodingGateWiring.entitlementPort,
            cacCodingGateWiring.livingDocumentEditContext,
        )
    private var activeChatId: ChatId? = null
    private val conversationHistory = mutableListOf<ChatMessage>()
    private val toolActivationRegistry = ToolSessionActivationRegistry(monotonicToolActivation)
    private var lastSeenRevision = 0L
    private var latestProviderTranscript: List<ChatMessage> = emptyList()
    private var hasBeenOfflineInSession = false

    private val transcriptBuilder =
        RustLoopTranscriptBuilder(committedInferenceTranscripts)
    private val compactionSummarizerDelegate =
        RustLoopCompactionSummarizer(
            provider = provider,
            modelType = modelType,
            compactionSummarizer = compactionSummarizer,
            deviceMemoryProbe = deviceMemoryProbe,
            inferenceFactoryProvider = inferenceFactoryProvider,
            rollingSummarizer = rollingSummarizer,
            resolveCompactionSummaryModel = resolveCompactionSummaryModel,
        )
    private val rustLoopToolExecutor =
        RustLoopToolExecutor(
            toolExecutor = toolExecutor,
            provider = provider,
            modelType = modelType,
            toolActivationRegistry = toolActivationRegistry,
            searchToolsHostCoordinator = searchToolsHostCoordinator,
            deviceEnvironmentRepository = deviceEnvironmentRepository,
            agentLoopPort = agentLoopPort,
            cacCodingToolGate = cacCodingToolGate,
            outboundToolConfirmationPort = outboundToolConfirmationPort,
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
            val attemptOutcomeEmitted = AtomicBoolean(false)
            val lastAttemptFailed = AtomicBoolean(false)
            try {
                val taintTracker = seedRustLoopTurn(prompt = prompt, options = options)
                val history = transcriptBuilder.buildHistory(options.chatId, conversationHistory.toList())
                val userContent = buildUserContent(prompt, options)
                val initialMessages = history + listOf(ChatMessage(Role.USER, userContent))
                val config = buildAgentLoopConfig(options, compactionSummarizerDelegate.resolveUtilitySummarizerCapability())
                val context =
                    RustLoopTurnContext(
                        startedAtMs, options, userContent, closeConversation,
                        attemptOutcomeEmitted = attemptOutcomeEmitted,
                        lastAttemptFailed = lastAttemptFailed,
                    )
                val harnessOutputBuffer = HarnessOutputSanitizer.StreamBuffer()
                val telemetrySequenceIndex = AtomicInteger(0)
                val producerScope: ProducerScope<InferenceEvent> = this
                val host =
                    buildRustLoopHost(
                        options = options,
                        taintTracker = taintTracker,
                        harnessOutputBuffer = harnessOutputBuffer,
                        modelTurnInProgress = context.modelTurnInProgress,
                        telemetrySequenceIndex = telemetrySequenceIndex,
                        scope = producerScope,
                        onAttemptOutcomeEmitted = { isFailure ->
                            context.attemptOutcomeEmitted.set(true)
                            context.lastAttemptFailed.set(isFailure)
                        },
                    )

                val sessionContext = buildSessionContext(options)
                agentLoopPort
                    .execute(
                        initialMessages = initialMessages,
                        config = config,
                        sessionContext = sessionContext,
                        host = host,
                    ).collect { event ->
                        handleRustLoopEvent(
                            scope = producerScope,
                            event = event,
                            context = context,
                        )
                    }
            } catch (e: SteerRetractedCancellationException) {
                // ENC-1258: no Finished cleanup send on this path (see
                // LiteRtTurnRunner): the driver cancel settle owns the outcome.
                throw e
            } catch (e: CancellationException) {
                DebugLog.d(TAG, "sendPrompt cancelled provider=$provider")
                send(InferenceEvent.Finished(modelType))
                throw e
            } catch (e: Exception) {
                emitUnhandledSendPromptFailure(startedAtMs, lastAttemptFailed, e)
                activeChatId?.let { cacCodingToolGate.onTerminalError(it) }
                send(InferenceEvent.Error(e, modelType))
            }
        }.flowOn(Dispatchers.IO)

    private suspend fun emitUnhandledSendPromptFailure(
        startedAtMs: Long,
        lastAttemptFailed: AtomicBoolean,
        cause: Exception,
    ) {
        if (!lastAttemptFailed.get()) {
            telemetry.emitInferenceExecutionOutcome(
                startedAtMs = startedAtMs,
                provider = resolvedTelemetryProvider(),
                modelId = resolvedTelemetryModelId(),
                success = false,
                errorType = inferenceFailureErrorType(failureKind = null, cause = cause),
                baseUrl = baseUrl,
                providerLabel = provider,
            )
        }
    }

    // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    private class RustLoopTurnContext(
        val startedAtMs: Long,
        val options: GenerationOptions,
        val userContent: String,
        val closeConversation: Boolean,
        val assistantText: StringBuilder = StringBuilder(),
        val sessionTurnIndex: AtomicInteger = AtomicInteger(0),
        val modelTurnInProgress: AtomicBoolean = AtomicBoolean(false),
        val attemptOutcomeEmitted: AtomicBoolean = AtomicBoolean(false),
        val lastAttemptFailed: AtomicBoolean = AtomicBoolean(false),
    )

    private fun seedRustLoopTurn(
        prompt: String,
        options: GenerationOptions,
    ): AgentTurnTaintTracker {
        activeChatId = options.chatId
        toolActivationRegistry.seedTurn(options.activeTools.map { it.name })
        val taintTracker = AgentTurnTaintTracker()
        val hasUntrustedContent =
            options.hasUntrustedContext || options.includedFiles.isNotEmpty() || prompt.contains("File attached:")
        if (hasUntrustedContent) {
            taintTracker.markUntrustedExternalContent()
        }
        return taintTracker
    }

    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    private fun buildRustLoopHost(
        options: GenerationOptions,
        taintTracker: AgentTurnTaintTracker,
        harnessOutputBuffer: HarnessOutputSanitizer.StreamBuffer,
        modelTurnInProgress: AtomicBoolean,
        telemetrySequenceIndex: AtomicInteger,
        scope: ProducerScope<InferenceEvent>,
        onAttemptOutcomeEmitted: (isFailure: Boolean) -> Unit,
    ): RustLoopAgentLoopHost =
        RustLoopAgentLoopHost(
            inner = inner,
            options = options,
            taintTracker = taintTracker,
            rustLoopToolExecutor = rustLoopToolExecutor,
            compactionSummarizerDelegate = compactionSummarizerDelegate,
            rollingSummarizer = rollingSummarizer,
            transcriptBuilder = transcriptBuilder,
            modelType = modelType,
            toolActivationRegistry = toolActivationRegistry,
            harnessOutputBuffer = harnessOutputBuffer,
            modelTurnInProgress = modelTurnInProgress,
            telemetrySequenceIndex = telemetrySequenceIndex,
            buildContextSidecars = { ids -> buildContextSidecars(ids) },
            onProviderTranscript = { latestProviderTranscript = it },
            sendEvent = { event -> scope.send(event) },
            telemetry = telemetry,
            cloudTurnSteerFeed = turnSessionRegistry?.let(::CloudTurnSteerFeed),
            providerLabel = provider,
            onAttemptOutcomeEmitted = onAttemptOutcomeEmitted,
        )

    private suspend fun handleRustLoopEvent(
        scope: ProducerScope<InferenceEvent>,
        event: AgentLoopEvent,
        context: RustLoopTurnContext,
    ) {
        when (event) {
            is AgentLoopEvent.TurnStarted -> {
                context.sessionTurnIndex.set(event.index)
                scope.send(InferenceEvent.AnswerStreamBoundary(modelType))
            }
            is AgentLoopEvent.TextToken ->
                handleTextTokenLoopEvent(scope = scope, event = event, context = context)
            is AgentLoopEvent.ThinkingToken -> scope.send(InferenceEvent.Thinking(event.text, modelType))
            // ENC-1239: arrived on the agent channel behind the turn's tokens;
            // forward in place so the boundary splits the streamed slice.
            is AgentLoopEvent.ModelTurnLifecycle ->
                scope.send(RustLoopLifecycleEventMapper.toInferenceEvent(event.event))
            is AgentLoopEvent.ToolCallsStarted,
            is AgentLoopEvent.ToolCallFinished,
            is AgentLoopEvent.ToolRepaired,
            ->
                handleToolLoopEvent(scope = scope, event = event)
            is AgentLoopEvent.TurnCompleted -> Unit
            is AgentLoopEvent.CompactionApplied ->
                scope.send(
                    InferenceEvent.CompactionApplied(
                        tier = event.tier,
                        tokensBefore = event.tokensBefore,
                        tokensAfter = event.tokensAfter,
                        modelType = modelType,
                        trigger = event.trigger,
                    ),
                )
            is AgentLoopEvent.KvCacheInvalidated -> {
                inner.clearAppendOnlyOnRustCompactionBoundary()
                DebugLog.i(TAG, "KV cache invalidated reason=${event.reason}")
            }
            is AgentLoopEvent.PreCompact ->
                scope.send(InferenceEvent.PreCompact(event.trigger, modelType)).also {
                    DebugLog.d(TAG, "pre_compact trigger=${event.trigger}")
                }
            is AgentLoopEvent.CompactionBoundaryApplied -> {
                inner.clearAppendOnlyOnRustCompactionBoundary(event.revisionAfter)
                lastSeenRevision = event.revisionAfter
                DebugLog.d(
                    TAG,
                    "append_only cleared on destructive compaction revision=${event.revisionAfter}",
                )
            }
            else -> handleTerminalLoopEvent(scope = scope, event = event, context = context)
        }
    }

    private suspend fun handleToolLoopEvent(
        scope: ProducerScope<InferenceEvent>,
        event: AgentLoopEvent,
    ) {
        when (event) {
            is AgentLoopEvent.ToolCallsStarted ->
                scope.send(InferenceEvent.ToolCallsStarted(event.calls, modelType))
            is AgentLoopEvent.ToolCallFinished ->
                scope.send(
                    InferenceEvent.ToolCallFinished(
                        callId = event.callId,
                        toolName = event.toolName,
                        resultJson = event.resultJson,
                        softFailure = event.softFailure,
                        truncated = event.truncated,
                        durationMs = event.durationMs,
                        modelType = modelType,
                    ),
                )
            is AgentLoopEvent.ToolRepaired ->
                scope.send(
                    InferenceEvent.ToolRepaired(
                        event.originalName,
                        event.resolvedName,
                        event.confidence,
                        modelType,
                    ),
                )
            else -> Unit
        }
    }

    private suspend fun handleTextTokenLoopEvent(
        scope: ProducerScope<InferenceEvent>,
        event: AgentLoopEvent.TextToken,
        context: RustLoopTurnContext,
    ) {
        val text =
            if (context.modelTurnInProgress.get()) {
                event.text
            } else {
                HarnessOutputSanitizer.sanitize(event.text)
            }
        context.assistantText.append(text)
        scope.send(InferenceEvent.PartialResponse(text, modelType))
    }

    private suspend fun handleTerminalLoopEvent(
        scope: ProducerScope<InferenceEvent>,
        event: AgentLoopEvent,
        context: RustLoopTurnContext,
    ) {
        when (event) {
            is AgentLoopEvent.PostCompact ->
                handlePostCompactLoopEvent(scope = scope, event = event)
            is AgentLoopEvent.Finished ->
                handleFinishedLoopEvent(scope = scope, context = context)
            is AgentLoopEvent.ModelApiRetryScheduled -> {
                context.assistantText.clear()
                scope.send(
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
                if (!context.lastAttemptFailed.get()) {
                    telemetry.emitInferenceExecutionOutcome(
                        startedAtMs = context.startedAtMs,
                        provider = resolvedTelemetryProvider(),
                        modelId = resolvedTelemetryModelId(),
                        success = false,
                        errorType = inferenceFailureErrorType(failureKind = event.failureKind, cause = event.cause),
                        baseUrl = baseUrl,
                        providerLabel = provider,
                    )
                }
                val errorToEmit =
                    event.cause ?: AgentFailureException(
                        kind = event.failureKind ?: ChatInferenceFailureKind.UNKNOWN,
                        message = "Agent loop failed: ${event.message}",
                    )
                scope.send(InferenceEvent.Error(errorToEmit, modelType))
            }
            else -> Unit
        }
    }

    private suspend fun handlePostCompactLoopEvent(
        scope: ProducerScope<InferenceEvent>,
        event: AgentLoopEvent.PostCompact,
    ) {
        if (event.transcriptRevisionAfter > lastSeenRevision) {
            lastSeenRevision = event.transcriptRevisionAfter
        }
        scope.send(
            InferenceEvent.PostCompact(
                trigger = event.trigger,
                summaryRef = event.summaryRef,
                historyRef = event.historyRef,
                modelType = modelType,
            ),
        )
        DebugLog.d(
            TAG,
            "post_compact trigger=${event.trigger} historyRef=${event.historyRef} " +
                "transcriptRevisionAfter=${event.transcriptRevisionAfter}",
        )
    }

    private suspend fun handleFinishedLoopEvent(
        scope: ProducerScope<InferenceEvent>,
        context: RustLoopTurnContext,
    ) {
        if (!context.attemptOutcomeEmitted.get()) {
            telemetry.emitInferenceExecutionOutcome(
                startedAtMs = context.startedAtMs,
                provider = resolvedTelemetryProvider(),
                modelId = resolvedTelemetryModelId(),
                success = true,
                baseUrl = baseUrl,
                providerLabel = provider,
            )
        }
        context.options.userMessageId?.let { userMessageId ->
            committedInferencePrompts.commit(
                userMessageId = userMessageId,
                content = context.userContent,
            )
        }
        val completedTranscript =
            latestProviderTranscript.takeIf { it.isNotEmpty() }
                ?: transcriptBuilder.buildFallbackTranscript(context.userContent, context.assistantText.toString())
        context.options.chatId?.let { chatId ->
            committedInferenceTranscripts.commit(
                chatId = chatId,
                messages = completedTranscript,
            )
        }
        conversationHistory.clear()
        conversationHistory.addAll(completedTranscript)
        latestProviderTranscript = emptyList()
        if (context.closeConversation) closeSession()
        scope.send(InferenceEvent.Finished(modelType))
    }

    private fun resolvedTelemetryModelId(): String =
        inner.resolvedModelId?.takeIf { it.isNotBlank() } ?: modelType.name

    private fun resolvedTelemetryProvider(): String =
        sanitizeTelemetryProvider(
            rawUrl = inner.telemetryProvider ?: inner.baseUrl,
            fallback = provider,
        )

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

    private fun buildSessionContext(options: GenerationOptions): AgentLoopSessionContext =
        AgentLoopSessionContext(
            chatId = options.chatId?.value,
            userMessageId = options.userMessageId?.value,
            assistantMessageId = options.assistantMessageId?.value,
            includedFiles = options.includedFiles,
        )

    private suspend fun buildContextSidecars(contextReferenceIds: List<String>): String? {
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

}

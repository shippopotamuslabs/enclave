package com.browntowndev.enclave.core.infrastructure.inference

import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.application.port.inference.AgentPolicyPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.ConversationTelemetryContext
import com.browntowndev.enclave.application.port.inference.DenyOutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationCancellationGate
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationEngineCreatorHolder
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationHistoryHandler
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationSessionCoordinator
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurn
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurnsProvider
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationModelRef
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtEngineRequest
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationRequestInputs
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationSignatureCache
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtConversationFactory
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtToolCallLoop
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtToolContext
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtTurnSnapshot
import com.browntowndev.enclave.core.infrastructure.inference.conversation.MemoryDiagnostics
import com.browntowndev.enclave.core.infrastructure.inference.conversation.NativeToolTurnRecorder
import com.browntowndev.enclave.core.infrastructure.inference.conversation.NoopAgentPolicyPort
import com.browntowndev.enclave.core.infrastructure.inference.conversation.resolveModelPath
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LiteRtNativeToolNames
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Thin facade over LiteRT conversation lifecycle. Delegates engine creation, tool execution,
 * signature caching, and history management to focused collaborators in `conversation/`.
 */
// ENC-1434 (TooManyFunctions): ConversationManagerPort impl; internal logic already sits in conversation/ delegates.
@Suppress("TooManyFunctions")
class ConversationManagerImpl
    // ENC-1434 (LongParameterList): Hilt @Inject constructor; each parameter is a distinct port in the provision graph.
    @Suppress("LongParameterList")
    constructor(
        private val externalFilesDirectory: ExternalFilesDirectoryPort,
        private val localModelRepository: LocalModelPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val toolExecutor: ToolExecutorPort,
        private val embeddingEnginePort: EmbeddingEnginePort,
        private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
        private val imageToPngBytes: suspend (String) -> ByteArray,
        nativeHeapAllocatedBytes: () -> Long = { 0L },
        private val monotonicToolActivation: MonotonicToolActivationPort,
        private val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort = NoopToolSearchEmbeddingCachePort,
        private val agentPolicyPort: AgentPolicyPort = NoopAgentPolicyPort,
        private val outboundToolConfirmationPort: OutboundToolConfirmationPort = DenyOutboundToolConfirmationPort,
        private val modelIntegrityVerifier: ModelFileIntegrityVerifierPort,
        private val toolSearchResolverPort: ToolSearchResolverPort,
        private val telemetry: Telemetry = NoopTelemetry,
        // ENC-1474: clock required in collaborators, defaulted only here at
        // the composition point and forwarded explicitly to the coordinator.
        private val clock: Clock = SystemClock(),
    ) : ConversationManagerPort, CompletedNativeToolTurnsProvider {
        private val cache = ConversationSignatureCache()
        private val nativeToolTurnRecorder = NativeToolTurnRecorder()
        private val memoryDiagnostics = MemoryDiagnostics(nativeHeapAllocatedBytes)
        private val cancellationGate = ConversationCancellationGate()

        init {
            cache.toolActivationRegistry =
                ToolSessionActivationRegistry(
                    monotonicToolActivation = monotonicToolActivation,
                    onActiveNamesUpdated = { names -> cache.activeToolNames = names },
                    onSearchDiscoveredNewTools = { invalidateLiteRtConversationForToolChange() },
                )
        }

        @VisibleForTesting
        internal val engineCreatorHolder = ConversationEngineCreatorHolder()

        private val factory: LiteRtConversationFactory by lazy {
            LiteRtConversationFactory(
                externalFilesDirectory = externalFilesDirectory,
                cache = cache,
                memoryDiagnostics = memoryDiagnostics,
            ) { modelPath, backend, visionBackend, contextWindow, cacheDir ->
                engineCreatorHolder.create(
                    request =
                        LiteRtEngineRequest(
                            modelPath = modelPath,
                            backend = backend,
                            visionBackend = visionBackend,
                            contextWindow = contextWindow,
                            cacheDir = cacheDir,
                        ),
                    defaultCreator = ::createEngine,
                )
            }
        }
        private val searchToolsHostCoordinator =
            SearchToolsHostCoordinator(
                embeddingEngine = embeddingEnginePort,
                toolSearchResolver = toolSearchResolverPort,
                embeddingCache = toolSearchEmbeddingCache,
                telemetry = telemetry,
                clock = clock,
            )
        private val toolLoop =
            LiteRtToolCallLoop(
                cache = cache,
                toolExecutor = toolExecutor,
                agentPolicyPort = agentPolicyPort,
                cancellationGate = cancellationGate,
                searchToolsHostCoordinator = searchToolsHostCoordinator,
                outboundToolConfirmationPort = outboundToolConfirmationPort,
                nativeToolTurnRecorder = nativeToolTurnRecorder,
            )
        private val sessionCoordinator: ConversationSessionCoordinator by lazy {
            ConversationSessionCoordinator(
                cache = cache,
                factory = factory,
                toolLoop = toolLoop,
                cancellationGate = cancellationGate,
                memoryDiagnostics = memoryDiagnostics,
                imageToPngBytes = imageToPngBytes,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
            )
        }
        private val mutex = Mutex()

        override fun beginGenerationRequest(): Int {
            val requestId = cancellationGate.beginRequest()
            toolLoop.resetForNewTurn()
            return requestId
        }

        override fun endGenerationRequest(requestId: Int) {
            cancellationGate.cancelCurrentGenerationIfOwner(requestId)
        }

        override fun cancelCurrentGeneration() {
            DebugLog.d(TAG, "cancelCurrentGeneration called")
            cancellationGate.cancelCurrentGeneration()
        }

        override fun cancelProcess() {
            DebugLog.i(TAG, "cancelProcess requested - resetting manager state")
            cancellationGate.cancelProcess()
            cache.conversationPort?.let { port ->
                DebugLog.d(TAG, "Triggering native cancelProcess on active port")
                port.cancelProcess()
            }
        }

        override suspend fun getConversation(
            modelType: ModelType,
            options: GenerationOptions?,
            onLoadingStarted: suspend () -> Unit,
        ): OnDeviceConversationPort =
            withContext(Dispatchers.IO) {
                cancellationGate.prepareForGetConversation()
                mutex.withLock {
                    val activeConfig =
                        activeModelProvider.getActiveConfiguration(modelType)
                            ?: throw IllegalStateException("No active configuration for $modelType")

                    validateModelType(modelType, activeConfig)

                    val configId = activeConfig.id as LocalModelConfigurationId
                    val asset =
                        localModelRepository.getAssetByConfigId(configId)
                            ?: throw IllegalStateException(
                                "No registered asset for config ${activeConfig.id}. Download a model first.",
                            )

                    val modelPath = getModelPath(asset.metadata.localFileName)
                    if (cache.engine == null || cache.currentModelPath != modelPath) {
                        modelIntegrityVerifier.verifyFile(
                            filePath = DownloadedModelPath(modelPath),
                            expectedSha256 = asset.metadata.sha256,
                            expectedSizeInBytes = asset.metadata.sizeInBytes,
                        )
                    }

                    sessionCoordinator.getConversation(
                        inputs =
                            ConversationRequestInputs(
                                modelRef = ConversationModelRef(modelType = modelType, configId = configId),
                                options = options,
                                activeConfig = activeConfig,
                                modelPath = modelPath,
                                isMultimodal = asset.metadata.isMultimodal,
                                contextWindow =
                                    activeConfig.contextWindow ?: ConversationSignatureCache.DEFAULT_CONTEXT_WINDOW,
                            ),
                        onLoadingStarted = onLoadingStarted,
                    )
                }
            }

        override suspend fun closeConversation() {
            mutex.withLock {
                factory.closeConversation()
            }
        }

        private fun invalidateLiteRtConversationForToolChange() {
            // ENC-1318: LiteRT exposes all eligible LiteRtNativeToolNames.CALLABLE tools
            // upfront from turn 1, so ordinary turns never add a new native @Tool provider.
            // Only invalidate if a newly activated tool is actually a LiteRT-callable native
            // tool absent from the current conversation signature.
            val currentKey = cache.currentSignature?.activeToolNamesKey ?: return
            val signedNames = currentKey.split(',').filter { it.isNotBlank() }.toSet()
            val hasNewCallableNativeTool =
                cache.activeToolNames.any { name ->
                    LiteRtNativeToolNames.isCallable(name) && name !in signedNames
                }
            if (hasNewCallableNativeTool) {
                cache.currentSignature = null
            }
        }

        override suspend fun setHistory(messages: List<ChatMessage>) {
            mutex.withLock {
                ConversationHistoryHandler.applyHistoryUpdate(
                    cache = cache,
                    messages = messages,
                    closeConversation = { factory.closeConversation() },
                )
            }
        }

        override fun completedNativeToolTurns(): List<CompletedNativeToolTurn> =
            nativeToolTurnRecorder.snapshot()

        override fun telemetryContext(): ConversationTelemetryContext =
            ConversationTelemetryContext(
                history = cache.history,
                systemPrompt = cache.currentSystemPrompt,
            )

        override suspend fun closeEngine() {
            mutex.withLock {
                factory.closeEngine()
            }
        }

        @VisibleForTesting
        internal fun getModelPath(filename: String): String =
            resolveModelPath(externalFilesDirectory.externalFilesDir()?.raw, filename)

        @VisibleForTesting
        internal fun createEngine(
            modelPath: String,
            backend: Backend,
            visionBackend: Backend?,
            contextWindow: Int,
            cacheDir: String?,
        ): Engine =
            Engine(
                EngineConfig(
                    modelPath = modelPath,
                    backend = backend,
                    visionBackend = visionBackend,
                    maxNumTokens = contextWindow,
                    cacheDir = cacheDir,
                ),
            )

        @VisibleForTesting
        internal suspend fun executeToolSafelyForTest(request: ToolCallRequest): String {
            val requestId = beginGenerationRequest()
            return toolLoop.executeToolSafely(request, defaultTurnContextForTest(requestId))
        }

        internal suspend fun executeToolSafelyForTest(
            request: ToolCallRequest,
            turnContext: LiteRtToolContext,
        ): String = toolLoop.executeToolSafely(request, turnContext)

        @VisibleForTesting
        internal fun defaultTurnContextForTest(requestId: Int = cancellationGate.currentRequestId()): LiteRtToolContext =
            LiteRtToolContext(
                modelType = ModelType.DEFAULT,
                chatId = null,
                userMessageId = null,
                toolLoop = toolLoop,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                turn =
                    LiteRtTurnSnapshot(
                        requestId = requestId,
                        systemPrompt = cache.currentSystemPrompt,
                        contextWindow = cache.currentContextWindow,
                        history = cache.history,
                        modelPath = cache.currentModelPath,
                        latestAssistantMessageId = cache.latestAssistantMessageId,
                        toolCatalog = cache.toolCatalog,
                        toolSearchIndex = cache.toolSearchIndex,
                        toolCallStrategy = cache.toolCallStrategy,
                        transientToolResultTokens = cache.transientToolResultTokens.get(),
                    ),
            )

        @VisibleForTesting
        internal var conversation
            get() = cache.conversation
            set(value) {
                cache.conversation = value
            }

        @VisibleForTesting
        internal var conversationPort
            get() = cache.conversationPort
            set(value) {
                cache.conversationPort = value
            }

        @VisibleForTesting
        internal var history
            get() = cache.history
            set(value) {
                cache.history = value
            }

        override fun isCurrentGenerationCancelled(): Boolean = cancellationGate.isCurrentGenerationCancelled

        override val currentCancellationEpoch: Int
            get() = cancellationGate.cancellationEpoch.get()

        @VisibleForTesting
        internal val cancellationEpoch
            get() = cancellationGate.cancellationEpoch

        @VisibleForTesting
        internal val currentRequestId
            get() = cancellationGate.currentRequestId()

        @VisibleForTesting
        internal val hasTransientToolResults
            get() = cache.hasTransientToolResults

        private fun validateModelType(
            modelType: ModelType,
            activeConfig: com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration,
        ) {
            if (modelType == ModelType.VISION) {
                throw IllegalStateException("ConversationManagerPort does not run vision models. Vision is API-only.")
            }
            if (!activeConfig.isLocal) {
                throw IllegalStateException(
                    "ConversationManagerPort cannot run API models. ModelType $modelType is mapped to an API configuration.",
                )
            }
        }

        companion object {
            private const val TAG = "ConversationManagerPort"
        }
    }

package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.application.port.auth.isNoAccount
import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.NoopCacSessionLifecyclePort
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.CommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.DenyOutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.NoopProvidedModelRoutingPort
import com.browntowndev.enclave.application.port.repository.ProvidedModelRoutingPort
import com.browntowndev.enclave.application.port.repository.NoopDeviceEnvironmentRepository
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.library.BuildLivingDocumentEditContextUseCase
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Provider

/**
 * Dynamic InferenceFactoryPort implementation.
 * Resolves the correct inference service (Llama, LiteRT) dynamically
 * based on the active model's file extension at inference time.
 */
// ENC-943 (LongParameterList, 36 params): Hilt DI constructor: each parameter is a distinct port/use case; grouping rejected: a holder would hide the injected graph from its provision site.
@Suppress("LongParameterList")
class InferenceFactoryImpl
    @Inject
    constructor(
        private val llamaInferenceFiles: LlamaInferenceFiles,
        private val defaultModelRepository: DefaultModelPort,
        private val localModelRepository: LocalModelPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val apiModelRepository: ApiModelPort,
        private val processThinkingTokens: ProcessThinkingTokensUseCase,
        private val llamaChatSessionManagerProvider: Provider<LlamaChatSessionManager>,
        private val conversationManagerProvider: Provider<ConversationManagerPort>,
        private val loggingPort: LoggingPort,
        private val inferenceLockManager: InferenceLockManager,
        private val toolExecutionEventPort: ToolExecutionEventPort,
        private val agentLoopPort: AgentLoopPort,
        private val toolExecutorPort: ToolExecutorPort,
        private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
        private val toolStreamGatePort: ToolStreamGatePort,
        private val inferenceFactoryProvider: Provider<InferenceFactoryPort>? = null,
        private val telemetrySupport: InferenceTelemetrySupport,
        private val telemetryEventPort: TelemetryEventPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val committedInferencePrompts: CommittedInferencePromptPort = NoopCommittedInferencePromptPort,
        private val committedInferenceTranscripts: CommittedInferenceTranscriptPort = NoopCommittedInferenceTranscriptPort,
        private val deviceEnvironmentRepository: DeviceEnvironmentPort = NoopDeviceEnvironmentRepository,
        private val embeddingEnginePort: EmbeddingEnginePort,
        private val monotonicToolActivation: MonotonicToolActivationPort,
        private val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort,
        private val toolSearchResolverPort: ToolSearchResolverPort,
        private val compactionSummarizer: CompactionSummarizerPort,
        private val deviceMemoryProbe: DeviceMemoryProbePort,
        private val outboundToolConfirmationPort: OutboundToolConfirmationPort = DenyOutboundToolConfirmationPort,
        private val cacSessionLifecyclePort: CacSessionLifecyclePort = NoopCacSessionLifecyclePort,
        private val entitlementPort: EntitlementPort = AlwaysEntitledEntitlementPort,
        private val modelIntegrityVerifier: ModelFileIntegrityVerifierPort,
        private val providedTokenPort: ProvidedInferenceTokenPort,
        private val providedEndpointPort: ProvidedEndpointsPort,
        private val providedHttpClient: okhttp3.OkHttpClient,
        private val providedModelRoutingPort: ProvidedModelRoutingPort = NoopProvidedModelRoutingPort,
        private val observeAccountPresenceUseCase: ObserveAccountPresenceUseCase,
        private val turnSessionRegistry: TurnSessionRegistry = TurnSessionRegistry(),
        private val buildLivingDocumentEditContextUseCase: BuildLivingDocumentEditContextUseCase? = null,
    ) : InferenceFactoryPort {
        // The cache creates and owns its maps and the mutex guarding them;
        // the factory holds only the cache instance.
        private val activeCache = ActiveServiceCache()

        private val apiAssignmentResolver =
            ApiAssignmentResolver(
                apiModelRepository = apiModelRepository,
                loggingPort = loggingPort,
                emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
            )

        private val rustLoopWrapperFactory =
            RustLoopWrapperFactory(
                loggingPort = loggingPort,
                telemetryEventPort = telemetryEventPort,
                wiring =
                    RustLoopWiring(
                        agentLoopPort = agentLoopPort,
                        toolExecutorPort = toolExecutorPort,
                        inferenceFactoryProvider = inferenceFactoryProvider ?: Provider { this },
                        activeModelProvider = activeModelProvider,
                        committedInferencePrompts = committedInferencePrompts,
                        committedInferenceTranscripts = committedInferenceTranscripts,
                        deviceEnvironmentRepository = deviceEnvironmentRepository,
                        embeddingEnginePort = embeddingEnginePort,
                        toolSearchResolverPort = toolSearchResolverPort,
                        toolSearchEmbeddingCache = toolSearchEmbeddingCache,
                        monotonicToolActivation = monotonicToolActivation,
                        compactionSummarizer = compactionSummarizer,
                        deviceMemoryProbe = deviceMemoryProbe,
                        outboundToolConfirmationPort = outboundToolConfirmationPort,
                        cacSessionLifecyclePort = cacSessionLifecyclePort,
                        entitlementPort = entitlementPort,
                        turnSessionRegistry = turnSessionRegistry,
                        buildLivingDocumentEditContext = buildLivingDocumentEditContextUseCase,
                    ),
            )

        private val localLlamaServiceFactory =
            LocalLlamaInferenceServiceFactory(
                llamaChatSessionManagerProvider = llamaChatSessionManagerProvider,
                conversationManagerProvider = conversationManagerProvider,
                processThinkingTokens = processThinkingTokens,
                loggingPort = loggingPort,
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                llamaInferenceFiles = llamaInferenceFiles,
                toolEnvelopeParserPort = toolEnvelopeParserPort,
                toolStreamGatePort = toolStreamGatePort,
                telemetrySupport = telemetrySupport,
                toolExecutionEventPort = toolExecutionEventPort,
                modelIntegrityVerifier = modelIntegrityVerifier,
                turnSessionRegistry = turnSessionRegistry,
                rustLoopWrapperFactory = rustLoopWrapperFactory,
                emitOperationOutcome = emitOperationOutcomeUseCase,
            )

        private val providedServiceResolver =
            ProvidedInferenceServiceResolver(
                cache = activeCache,
                tokenPort = providedTokenPort,
                endpointPort = providedEndpointPort,
                httpClient = providedHttpClient,
                loggingPort = loggingPort,
                rustLoopWrapperFactory = rustLoopWrapperFactory,
                providedModelRoutingPort = providedModelRoutingPort,
            )

        private val apiResolver =
            InferenceFactoryApiResolver(
                apiModelRepository = apiModelRepository,
                providedTokenPort = providedTokenPort,
                providedEndpointPort = providedEndpointPort,
                providedHttpClient = providedHttpClient,
                loggingPort = loggingPort,
                rustLoopWrapperFactory = rustLoopWrapperFactory,
                activeCache = activeCache,
            )

        private val localServiceResolver =
            LocalInferenceServiceResolver(
                localModelRepository = localModelRepository,
                defaultModelRepository = defaultModelRepository,
                apiAssignmentResolver = apiAssignmentResolver,
                cache = activeCache,
                localLlamaServiceFactory = localLlamaServiceFactory,
                resolveOrCreateVaultedService = apiResolver::resolveOrCreateVaultedService,
                observeAccountPresenceUseCase = observeAccountPresenceUseCase,
            )

        private val localRunner =
            InferenceFactoryLocalRunner(
                defaultModelRepository = defaultModelRepository,
                inferenceLockManager = inferenceLockManager,
                loggingPort = loggingPort,
                providedServiceResolver = providedServiceResolver,
                localServiceResolver = localServiceResolver,
            )

        override suspend fun <T> withInferenceService(
            modelType: ModelType,
            block: suspend (LlmInferencePort) -> T,
        ): T = runTranslatingIoExceptions { localRunner.withInferenceServiceImpl(modelType, block) }

        override suspend fun <T> withInferenceServiceForLocalConfig(
            configId: com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T = runTranslatingIoExceptions { localRunner.withInferenceServiceForLocalConfigImpl(configId, block) }

        override suspend fun <T> withRawApiServiceForConfig(
            configId: ApiModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T {
            requireCloudExecutionAllowed()
            val service = withContext(Dispatchers.IO) { apiResolver.resolveRawServiceForApiConfig(configId) }
            return try {
                block(service)
            } finally {
                service.closeSession()
            }
        }

        override suspend fun <T> withApiServiceForConfig(
            configId: ApiModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T {
            requireCloudExecutionAllowed()
            val service = withContext(Dispatchers.IO) { apiResolver.resolveWrappedApiServiceForConfig(configId) }
            return try {
                block(service)
            } finally {
                service.closeSession()
            }
        }

        override suspend fun <T> withProvidedServiceForModel(
            configId: com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T {
            requireCloudExecutionAllowed()
            return runTranslatingIoExceptions { localRunner.withProvidedServiceForModelImpl(configId, block) }
        }

        private suspend fun requireCloudExecutionAllowed() {
            if (observeAccountPresenceUseCase().first().isNoAccount) {
                throw InferenceModelNotConfiguredException(
                    "Cloud models are unavailable without an account.",
                )
            }
        }

        // Single IOException ladder for the delegating factory methods:
        // cancellation and InferenceIOException pass through unchanged, a
        // raw IOException surfaces as InferenceIOException.
        private suspend fun <T> runTranslatingIoExceptions(block: suspend () -> T): T =
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: InferenceIOException) {
                throw e
            } catch (e: java.io.IOException) {
                throw InferenceIOException(message = e.message, cause = e)
            }

    }

package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.NoopCacSessionLifecyclePort
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.application.port.download.Sha256ModelFileIntegrityVerifier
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
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.NoopDeviceEnvironmentRepository
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.InferenceType
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal typealias FactoryServiceIdentity = InferenceFactoryImpl.ServiceIdentity
internal typealias FactoryOpenRouterRoutingIdentity = InferenceFactoryImpl.OpenRouterRoutingIdentity

/**
 * Dynamic InferenceFactoryPort implementation.
 * Resolves the correct inference service (Llama, LiteRT) dynamically
 * based on the active model's file extension at inference time.
 */
@Suppress("LongParameterList", "LongMethod", "LargeClass", "ThrowsCount")
class InferenceFactoryImpl
    @Inject
    constructor(
        private val openRouterAppInfo: OpenRouterAppInfo,
        private val llamaInferenceFiles: LlamaInferenceFiles,
        private val defaultModelRepository: DefaultModelPort,
        private val localModelRepository: LocalModelPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val apiModelRepository: ApiModelPort,
        private val apiKeyProvider: ApiKeyProviderPort,
        private val processThinkingTokens: ProcessThinkingTokensUseCase,
        private val llamaChatSessionManagerProvider: Provider<LlamaChatSessionManager>,
        private val conversationManagerProvider: Provider<ConversationManagerPort>,
        private val openAiClientProvider: OpenAiClientProviderPort,
        private val anthropicClientProvider: AnthropicClientProviderPort,
        private val googleGenAiClientProvider: GoogleGenAiClientProviderPort,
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
        private val modelIntegrityVerifier: ModelFileIntegrityVerifierPort = Sha256ModelFileIntegrityVerifier,
        private val cryptoManager: CryptoManagerPort? = null,
    ) : InferenceFactoryPort {
        companion object {
            private const val TAG = "InferenceFactory"
        }

        private val apiAssignmentResolver =
            ApiAssignmentResolver(
                apiModelRepository = apiModelRepository,
                apiKeyProvider = apiKeyProvider,
                loggingPort = loggingPort,
                telemetryEventPort = telemetryEventPort,
            )

        private val apiServiceBuilder =
            ApiInferenceServiceBuilder(
                openAiClientProvider = openAiClientProvider,
                anthropicClientProvider = anthropicClientProvider,
                googleGenAiClientProvider = googleGenAiClientProvider,
                loggingPort = loggingPort,
                toolEnvelopeParserPort = toolEnvelopeParserPort,
                toolStreamGatePort = toolStreamGatePort,
                telemetrySupport = telemetrySupport,
                telemetryEventPort = telemetryEventPort,
                openRouterAppInfo = openRouterAppInfo,
                decryptBytesProvider = { mediaDecryptor() },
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
                    ),
            )

        private val localServiceResolver =
            LocalInferenceServiceResolver(
                object : LocalServiceResolverHost {
                    override val localModelRepository get() = this@InferenceFactoryImpl.localModelRepository
                    override val defaultModelRepository get() = this@InferenceFactoryImpl.defaultModelRepository
                    override val apiAssignmentResolver get() = this@InferenceFactoryImpl.apiAssignmentResolver
                    override val mutex get() = this@InferenceFactoryImpl.mutex
                    override val activeIdentities get() = this@InferenceFactoryImpl.activeIdentities
                    override val activeServices get() = this@InferenceFactoryImpl.activeServices

                    override suspend fun removeServiceFor(modelType: ModelType) =
                        this@InferenceFactoryImpl.removeServiceFor(modelType)

                    override suspend fun resolveOrCreateApiService(
                        modelType: ModelType,
                        resolved: ApiAssignmentResolution.Resolved,
                    ): LlmInferencePort = this@InferenceFactoryImpl.resolveOrCreateApiService(modelType, resolved)

                    override fun createLocalService(
                        extension: String,
                        modelType: ModelType,
                    ): LlmInferencePort = this@InferenceFactoryImpl.createLocalService(extension, modelType)
                },
            )

        internal sealed interface ServiceIdentity {
            data class Api(
                val modelType: ModelType,
                val configId: ApiModelConfigurationId,
                val credentialsId: ApiCredentialsId,
                val provider: ApiProvider,
                val modelId: String,
                val baseUrl: String?,
                val reasoningEffort: String?,
                val openRouterRouting: OpenRouterRoutingIdentity,
                val googleApiVersion: String?,
                val headersHash: String,
                val apiKeyHash: String,
            ) : ServiceIdentity

            data class Local(
                val modelSha256: String,
                val extension: String,
            ) : ServiceIdentity
        }

        internal data class OpenRouterRoutingIdentity(
            val providerSort: String,
            val allowFallbacks: Boolean,
            val requireParameters: Boolean,
            val dataCollectionPolicy: String,
            val zeroDataRetention: Boolean,
            val preferredProvider: String?,
        )

        private val activeIdentities = mutableMapOf<ModelType, ServiceIdentity>()
        private val activeServices = mutableMapOf<ModelType, LlmInferencePort>()

        private val mutex = Mutex()

        override suspend fun <T> withInferenceService(
            modelType: ModelType,
            block: suspend (LlmInferencePort) -> T,
        ): T =
            try {
                withInferenceServiceImpl(modelType, block)
            } catch (e: CancellationException) {
                throw e
            } catch (e: InferenceIOException) {
                throw e
            } catch (e: java.io.IOException) {
                throw InferenceIOException(message = e.message, cause = e)
            }

        override suspend fun <T> withInferenceServiceForLocalConfig(
            configId: com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T =
            try {
                withInferenceServiceForLocalConfigImpl(configId, block)
            } catch (e: CancellationException) {
                throw e
            } catch (e: InferenceIOException) {
                throw e
            } catch (e: java.io.IOException) {
                throw InferenceIOException(message = e.message, cause = e)
            }

        private suspend fun <T> withInferenceServiceImpl(
            modelType: ModelType,
            block: suspend (LlmInferencePort) -> T,
        ): T {
            val defaultAssignment =
                withContext(Dispatchers.IO) {
                    defaultModelRepository.getDefault(modelType)
                }
            val lockType = resolveLockType(modelType, defaultAssignment)

            if (!inferenceLockManager.acquireLock(lockType)) {
                throw InferenceBusyException()
            }

            loggingPort.info(TAG, "AgentLoop: [agent_core] modelType=$modelType")

            val service =
                try {
                    withContext(Dispatchers.IO) {
                        localServiceResolver.resolveService(modelType, defaultAssignment)
                    }
                } catch (e: CancellationException) {
                    inferenceLockManager.releaseLock(lockType)
                    throw e
                } catch (e: Exception) {
                    inferenceLockManager.releaseLock(lockType)
                    throw e
                }

            return try {
                block(service)
            } finally {
                inferenceLockManager.releaseLock(lockType)
            }
        }

        private suspend fun <T> withInferenceServiceForLocalConfigImpl(
            configId: com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T {
            // Override presets use the on-device lock since they load local weights.
            val lockType = InferenceType.ON_DEVICE

            if (!inferenceLockManager.acquireLock(lockType)) {
                throw InferenceBusyException()
            }

            loggingPort.info(TAG, "AgentLoop: [agent_core] localOverrideConfigId=$configId")

            val service =
                try {
                    withContext(Dispatchers.IO) {
                        localServiceResolver.resolveLocalServiceForConfigId(configId)
                    }
                } catch (e: CancellationException) {
                    inferenceLockManager.releaseLock(lockType)
                    throw e
                } catch (e: Exception) {
                    inferenceLockManager.releaseLock(lockType)
                    throw e
                }

            return try {
                block(service)
            } finally {
                inferenceLockManager.releaseLock(lockType)
            }
        }

        private fun resolveLockType(
            modelType: ModelType,
            defaultAssignment: DefaultModelAssignment?,
        ): InferenceType =
            when {
                modelType == ModelType.VISION -> InferenceType.BYOK
                defaultAssignment?.apiConfigId != null -> InferenceType.BYOK
                else -> InferenceType.ON_DEVICE
            }


        override suspend fun <T> withRawApiServiceForConfig(
            configId: ApiModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T {
            val service = withContext(Dispatchers.IO) { resolveRawServiceForApiConfig(configId) }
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
            val service = withContext(Dispatchers.IO) { resolveWrappedApiServiceForConfig(configId) }
            return try {
                block(service)
            } finally {
                service.closeSession()
            }
        }

        private data class ResolvedApiService(
            val service: RustCompatibleInferenceService,
            val providerName: String,
        )

        private suspend fun resolveRawServiceForApiConfig(configId: ApiModelConfigurationId): RustCompatibleInferenceService =
            resolveRawApiServiceForConfig(configId).service

        private suspend fun resolveWrappedApiServiceForConfig(configId: ApiModelConfigurationId): LlmInferencePort {
            // Chat override ("Other") drives the service via sendPrompt, so it needs the
            // RustLoopInferenceService wrapper (the raw SDK services intentionally throw on
            // sendPrompt). This mirrors the wrap applied by the slot resolution paths.
            val resolved = resolveRawApiServiceForConfig(configId)
            return apiServiceBuilder.wrapWithRustLoop(
                service = resolved.service,
                provider = resolved.providerName,
                modelType = ModelType.MAIN,
            )
        }

        /**
         * Shared resolution for both by-config entry points: looks up the config, its
         * credentials, and the API key, then builds the raw SDK service. Callers decide
         * whether to wrap it in [ApiInferenceServiceBuilder.wrapWithRustLoop] based on how they drive inference.
         */
        private suspend fun resolveRawApiServiceForConfig(configId: ApiModelConfigurationId): ResolvedApiService {
            val apiConfig =
                apiModelRepository.getConfigurationById(configId)
                    ?: throw InferenceModelNotConfiguredException("No model configuration found for id=$configId")
            val apiCreds =
                apiModelRepository.getCredentialsById(apiConfig.apiCredentialsId)
                    ?: throw InferenceModelNotConfiguredException("No credentials for config id=$configId")
            val apiKey =
                apiKeyProvider.getApiKey(apiCreds.credentialAlias)
                    ?: throw InferenceModelNotConfiguredException("No API key for alias=${apiCreds.credentialAlias}")

            val requestHeaders = apiServiceBuilder.buildRequestHeaders(apiCreds.provider, apiConfig.customHeaders)
            val resolvedBaseUrl = apiCreds.baseUrl?.takeIf { it.isNotBlank() } ?: apiCreds.provider.defaultBaseUrl()

            val service =
                apiServiceBuilder.buildUncachedApiService(
                    apiConfig = apiConfig,
                    apiCreds = apiCreds,
                    apiKey = apiKey,
                    requestHeaders = requestHeaders,
                    resolvedBaseUrl = resolvedBaseUrl,
                    modelType = ModelType.MAIN,
                ) as RustCompatibleInferenceService
            return ResolvedApiService(service = service, providerName = apiCreds.provider.name)
        }


        // ENC-356 F4: synchronous decryptor for encrypted-at-rest chat images on
        // the cloud path; null when no crypto port is wired (tests), in which case
        // mappers refuse encrypted files loudly instead of sending ciphertext.
        private fun mediaDecryptor(): ((ByteArray) -> ByteArray?)? {
            val manager = cryptoManager ?: return null
            val cipher = EncryptedMediaFileCipher(manager)
            return { stored -> (cipher.decryptStored(stored) as? MediaFileReadResult.Ok)?.bytes }
        }



        private fun createLocalService(
            extension: String,
            modelType: ModelType,
        ): LlmInferencePort =
            when (extension) {
                "gguf" -> {
                    apiServiceBuilder.wrapWithRustLoop(
                        service =
                            LlamaInferenceServiceImpl(
                                sessionManager = llamaChatSessionManagerProvider.get(),
                                processThinkingTokens = processThinkingTokens,
                                loggingPort = loggingPort,
                                localModelRepository = localModelRepository,
                                activeModelProvider = activeModelProvider,
                                files = llamaInferenceFiles,
                                modelType = modelType,
                                toolEnvelopeParserPort = toolEnvelopeParserPort,
                                toolStreamGatePort = toolStreamGatePort,
                                telemetrySupport = telemetrySupport,
                                modelIntegrityVerifier = modelIntegrityVerifier,
                            ),
                        provider = "LLAMA",
                        modelType = modelType,
                    )
                }
                "litertlm" -> {
                    LiteRtInferenceServiceImpl(
                        conversationManager = conversationManagerProvider.get(),
                        loggingPort = loggingPort,
                        processThinkingTokens = processThinkingTokens,
                        toolExecutionEventPort = toolExecutionEventPort,
                        modelType = modelType,
                        telemetrySupport = telemetrySupport,
                    )
                }
                else -> {
                    LiteRtInferenceServiceImpl(
                        conversationManager = conversationManagerProvider.get(),
                        loggingPort = loggingPort,
                        processThinkingTokens = processThinkingTokens,
                        toolExecutionEventPort = toolExecutionEventPort,
                        modelType = modelType,
                        telemetrySupport = telemetrySupport,
                    )
                }
            }

        private suspend fun resolveOrCreateApiService(
            modelType: ModelType,
            resolved: ApiAssignmentResolution.Resolved,
        ): LlmInferencePort {
            val apiConfig = resolved.apiConfig
            val apiCreds = resolved.apiCreds
            val apiKey = resolved.apiKey
            val requestHeaders = apiServiceBuilder.buildRequestHeaders(apiCreds.provider, apiConfig.customHeaders)
            val resolvedBaseUrl = apiCreds.baseUrl?.takeIf { it.isNotBlank() } ?: apiCreds.provider.defaultBaseUrl()
            val requestedIdentity =
                apiServiceBuilder.createApiIdentity(
                    modelType = modelType,
                    apiConfig = apiConfig,
                    apiCredentials = apiCreds,
                    apiKey = apiKey,
                    requestHeaders = requestHeaders,
                    resolvedBaseUrl = resolvedBaseUrl,
                )

            return mutex.withLock {
                if (activeIdentities[modelType] == requestedIdentity) {
                    return@withLock requireNotNull(activeServices[modelType]) {
                        "Active service for $modelType was checked present above"
                    }
                }

                removeServiceFor(modelType)

                val newService =
                    apiServiceBuilder.buildUncachedApiService(
                        apiConfig = apiConfig,
                        apiCreds = apiCreds,
                        apiKey = apiKey,
                        requestHeaders = requestHeaders,
                        resolvedBaseUrl = resolvedBaseUrl,
                        modelType = modelType,
                    )

                val finalService = apiServiceBuilder.wrapWithRustLoop(newService, apiCreds.provider.name, modelType)
                activeServices[modelType] = finalService
                activeIdentities[modelType] = requestedIdentity
                return@withLock finalService
            }
        }

        private suspend fun removeServiceFor(modelType: ModelType) {
            val currentIdentity = activeIdentities[modelType] ?: return
            val currentService = activeServices[modelType] ?: return

            activeServices.remove(modelType)
            activeIdentities.remove(modelType)

            // If no other modelType is using this identity, close the session
            if (activeIdentities.none { it.value == currentIdentity }) {
                currentService.closeSession()
            }
        }


    }

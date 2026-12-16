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
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.InferenceType
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.JTokkitTokenCounter
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
            private const val GEMINI_API_VERSION = "v1alpha"
            private const val HTTP_HEADER_ASCII_MIN = 32
            private const val HTTP_HEADER_ASCII_MAX = 126
            private const val OPENROUTER_TITLE_MAX_LENGTH = 128
        }

        private sealed interface ServiceIdentity {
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

        private data class OpenRouterRoutingIdentity(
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
                        resolveService(modelType, defaultAssignment)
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
                        resolveLocalServiceForConfigId(configId)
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

        /**
         * Resolves a local inference service for an explicit override config id,
         * bypassing slot assignment. Keys the active-service cache on the override
         * config id so the override preset's model weights are loaded.
         */
        @Suppress("ReturnCount", "CyclomaticComplexMethod", "LongMethod")
        private suspend fun resolveLocalServiceForConfigId(
            configId: com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId,
        ): LlmInferencePort {
            // Use a synthetic ModelType.MAIN key for the override slot so it never
            // collides with the FAST/THINKING slot caches and gets its own lifecycle.
            val overrideSlot = ModelType.MAIN

            val asset =
                try {
                    localModelRepository.getAssetByConfigId(configId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw InferenceModelNotConfiguredException("Failed to fetch override asset for config $configId", e)
                }
            if (asset == null) {
                throw InferenceModelNotConfiguredException("No override asset found for config $configId")
            }

            val filename = asset.metadata.localFileName
            val extension = filename.substringAfterLast('.', "")
            val requestedIdentity =
                ServiceIdentity.Local(
                    modelSha256 = asset.metadata.sha256,
                    extension = extension,
                )

            return mutex.withLock {
                if (activeIdentities[overrideSlot] == requestedIdentity) {
                    return@withLock requireNotNull(activeServices[overrideSlot]) {
                        "Active service for the override slot was checked present above"
                    }
                }

                // Check if ANY other modelType is already using this exact local identity
                val existingEntry = activeIdentities.entries.find { it.value == requestedIdentity }
                if (existingEntry != null) {
                    val existingService =
                        requireNotNull(activeServices[existingEntry.key]) {
                            "Active service for the existing identity was checked present above"
                        }
                    removeServiceFor(overrideSlot)
                    activeServices[overrideSlot] = existingService
                    activeIdentities[overrideSlot] = requestedIdentity
                    return@withLock existingService
                }

                // Enforce single local engine constraint to prevent OOM
                val localIdentitiesToClose =
                    activeIdentities
                        .filterValues { it is ServiceIdentity.Local }
                        .keys
                        .toList()
                localIdentitiesToClose.forEach { key ->
                    removeServiceFor(key)
                }

                removeServiceFor(overrideSlot)

                val newService =
                    when (extension) {
                        "gguf" -> {
                            wrapWithRustLoop(
                                service =
                                    LlamaInferenceServiceImpl(
                                        sessionManager = llamaChatSessionManagerProvider.get(),
                                        processThinkingTokens = processThinkingTokens,
                                        loggingPort = loggingPort,
                                        localModelRepository = localModelRepository,
                                        activeModelProvider = activeModelProvider,
                                        files = llamaInferenceFiles,
                                        modelType = overrideSlot,
                                        toolEnvelopeParserPort = toolEnvelopeParserPort,
                                        toolStreamGatePort = toolStreamGatePort,
                                        telemetrySupport = telemetrySupport,
                                        modelIntegrityVerifier = modelIntegrityVerifier,
                                    ),
                                provider = "LLAMA",
                                modelType = overrideSlot,
                            )
                        }
                        "litertlm" -> {
                            LiteRtInferenceServiceImpl(
                                conversationManager = conversationManagerProvider.get(),
                                loggingPort = loggingPort,
                                processThinkingTokens = processThinkingTokens,
                                toolExecutionEventPort = toolExecutionEventPort,
                                modelType = overrideSlot,
                                telemetrySupport = telemetrySupport,
                            )
                        }
                        else -> {
                            LiteRtInferenceServiceImpl(
                                conversationManager = conversationManagerProvider.get(),
                                loggingPort = loggingPort,
                                processThinkingTokens = processThinkingTokens,
                                toolExecutionEventPort = toolExecutionEventPort,
                                modelType = overrideSlot,
                                telemetrySupport = telemetrySupport,
                            )
                        }
                    }

                activeServices[overrideSlot] = newService
                activeIdentities[overrideSlot] = requestedIdentity
                return newService
            }
        }

        @Suppress("ReturnCount", "CyclomaticComplexMethod", "LongMethod")
        private suspend fun resolveService(
            modelType: ModelType,
            defaultAssignment: DefaultModelAssignment? = null,
        ): LlmInferencePort {
            val assignment = defaultAssignment ?: defaultModelRepository.getDefault(modelType)
            if (assignment == null) {
                throw InferenceModelNotConfiguredException("No default assignment for $modelType")
            }

            if (modelType == ModelType.VISION) {
                val apiConfigId =
                    assignment.apiConfigId
                        ?: throw InferenceModelNotConfiguredException("Vision slot is API-only and requires an API configuration.")
                val apiConfig = apiModelRepository.getConfigurationById(apiConfigId)
                val apiCreds = apiConfig?.let { apiModelRepository.getCredentialsById(it.apiCredentialsId) }
                val apiKey = apiCreds?.let { apiKeyProvider.getApiKey(it.credentialAlias) }

                if (apiConfig == null || apiCreds == null || apiKey == null) {
                    throw InferenceModelNotConfiguredException("Vision slot requires a configured API vision model and credentials.")
                }

                val requestHeaders = buildRequestHeaders(apiCreds.provider, apiConfig.customHeaders)
                val resolvedBaseUrl = apiCreds.baseUrl?.takeIf { it.isNotBlank() } ?: apiCreds.provider.defaultBaseUrl()
                val requestedIdentity =
                    createApiIdentity(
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
                        buildUncachedApiService(
                            apiConfig = apiConfig,
                            apiCreds = apiCreds,
                            apiKey = apiKey,
                            requestHeaders = requestHeaders,
                            resolvedBaseUrl = resolvedBaseUrl,
                            modelType = modelType,
                        )

                    val finalService = wrapWithRustLoop(newService, apiCreds.provider.name, modelType)
                    activeServices[modelType] = finalService
                    activeIdentities[modelType] = requestedIdentity
                    return finalService
                }
            }

            val apiConfigId = assignment.apiConfigId
            if (apiConfigId != null) {
                val apiConfig = apiModelRepository.getConfigurationById(apiConfigId)
                val apiCreds = apiConfig?.let { apiModelRepository.getCredentialsById(it.apiCredentialsId) }
                val apiKey = apiCreds?.let { apiKeyProvider.getApiKey(it.credentialAlias) }

                if (apiConfig == null || apiCreds == null || apiKey == null) {
                    val mismatch =
                        describeApiAssignmentMismatch(
                            modelType = modelType,
                            apiConfigId = apiConfigId,
                            apiConfig = apiConfig,
                            apiCreds = apiCreds,
                            apiKey = apiKey,
                        )
                    loggingPort.error(TAG, mismatch.logMessage)
                    emitAssignmentMismatchTelemetry(mismatch)
                    if (assignment.localConfigId == null) {
                        throw InferenceModelNotConfiguredException(mismatch.userMessage)
                    }
                    // Fallback to on-device logic below only when a local config is also assigned.
                } else {
                    val requestHeaders = buildRequestHeaders(apiCreds.provider, apiConfig.customHeaders)
                    val resolvedBaseUrl = apiCreds.baseUrl?.takeIf { it.isNotBlank() } ?: apiCreds.provider.defaultBaseUrl()
                    val requestedIdentity =
                        createApiIdentity(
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
                            buildUncachedApiService(
                                apiConfig = apiConfig,
                                apiCreds = apiCreds,
                                apiKey = apiKey,
                                requestHeaders = requestHeaders,
                                resolvedBaseUrl = resolvedBaseUrl,
                                modelType = modelType,
                            )

                        val finalService = wrapWithRustLoop(newService, apiCreds.provider.name, modelType)
                        activeServices[modelType] = finalService
                        activeIdentities[modelType] = requestedIdentity
                        return finalService
                    }
                }
            }

            val localConfigId = assignment.localConfigId
            if (localConfigId == null) {
                throw InferenceModelNotConfiguredException("No local or API config assigned for $modelType")
            }

            val asset =
                try {
                    localModelRepository.getAssetByConfigId(localConfigId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw InferenceModelNotConfiguredException("Failed to fetch asset for config $localConfigId ($modelType)", e)
                }

            if (asset == null) {
                throw InferenceModelNotConfiguredException("No asset found for config $localConfigId ($modelType)")
            }

            val filename = asset.metadata.localFileName
            val extension = filename.substringAfterLast('.', "")
            val requestedIdentity =
                ServiceIdentity.Local(
                    modelSha256 = asset.metadata.sha256,
                    extension = extension,
                )

            return mutex.withLock {
                if (activeIdentities[modelType] == requestedIdentity) {
                    return@withLock requireNotNull(activeServices[modelType]) {
                        "Active service for $modelType was checked present above"
                    }
                }

                // Check if ANY other modelType is already using this exact local identity
                val existingEntry = activeIdentities.entries.find { it.value == requestedIdentity }
                if (existingEntry != null) {
                    val existingService =
                        requireNotNull(activeServices[existingEntry.key]) {
                            "Active service for the existing identity was checked present above"
                        }
                    removeServiceFor(modelType)
                    activeServices[modelType] = existingService
                    activeIdentities[modelType] = requestedIdentity
                    return@withLock existingService
                }

                // Enforce single local engine constraint to prevent OOM
                val localIdentitiesToClose =
                    activeIdentities
                        .filterValues { it is ServiceIdentity.Local }
                        .keys
                        .toList()
                localIdentitiesToClose.forEach { key ->
                    removeServiceFor(key)
                }

                removeServiceFor(modelType)

                val newService =
                    when (extension) {
                        "gguf" -> {
                            wrapWithRustLoop(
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

                activeServices[modelType] = newService
                activeIdentities[modelType] = requestedIdentity
                return newService
            }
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
            return wrapWithRustLoop(
                service = resolved.service,
                provider = resolved.providerName,
                modelType = ModelType.MAIN,
            )
        }

        /**
         * Shared resolution for both by-config entry points: looks up the config, its
         * credentials, and the API key, then builds the raw SDK service. Callers decide
         * whether to wrap it in [wrapWithRustLoop] based on how they drive inference.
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

            val requestHeaders = buildRequestHeaders(apiCreds.provider, apiConfig.customHeaders)
            val resolvedBaseUrl = apiCreds.baseUrl?.takeIf { it.isNotBlank() } ?: apiCreds.provider.defaultBaseUrl()

            val service =
                buildUncachedApiService(
                    apiConfig = apiConfig,
                    apiCreds = apiCreds,
                    apiKey = apiKey,
                    requestHeaders = requestHeaders,
                    resolvedBaseUrl = resolvedBaseUrl,
                    modelType = ModelType.MAIN,
                ) as RustCompatibleInferenceService
            return ResolvedApiService(service = service, providerName = apiCreds.provider.name)
        }

        private fun buildUncachedApiService(
            apiConfig: ApiModelConfiguration,
            apiCreds: ApiCredentials,
            apiKey: String,
            requestHeaders: Map<String, String>,
            resolvedBaseUrl: String?,
            modelType: ModelType,
        ): LlmInferencePort =
            ApiInferenceServiceFactory.buildUncachedService(
                apiConfig = apiConfig,
                apiCreds = apiCreds,
                apiKey = apiKey,
                requestHeaders = requestHeaders,
                resolvedBaseUrl = resolvedBaseUrl,
                modelType = modelType,
                openAiClientProvider = openAiClientProvider,
                anthropicClientProvider = anthropicClientProvider,
                googleGenAiClientProvider = googleGenAiClientProvider,
                loggingPort = loggingPort,
                toolEnvelopeParserPort = toolEnvelopeParserPort,
                toolStreamGatePort = toolStreamGatePort,
                telemetrySupport = telemetrySupport,
                telemetryEventPort = telemetryEventPort,
                decryptBytes = mediaDecryptor(),
            )

        // ENC-356 F4: synchronous decryptor for encrypted-at-rest chat images on
        // the cloud path; null when no crypto port is wired (tests), in which case
        // mappers refuse encrypted files loudly instead of sending ciphertext.
        private fun mediaDecryptor(): ((ByteArray) -> ByteArray?)? {
            val manager = cryptoManager ?: return null
            val cipher = EncryptedMediaFileCipher(manager)
            return { stored -> (cipher.decryptStored(stored) as? MediaFileReadResult.Ok)?.bytes }
        }

        private fun wrapWithRustLoop(
            service: LlmInferencePort,
            provider: String,
            modelType: ModelType,
        ): LlmInferencePort =
            if (service is RustCompatibleInferenceService) {
                RustLoopInferenceService(
                    inner = service,
                    agentLoopPort = agentLoopPort,
                    toolExecutor = toolExecutorPort,
                    loggingPort = loggingPort,
                    provider = provider,
                    modelType = modelType,
                    inferenceFactoryProvider = inferenceFactoryProvider ?: Provider { this },
                    rollingSummarizer = RollingSummarizer(JTokkitTokenCounter),
                    resolveCompactionSummaryModel =
                        ResolveCompactionSummaryModelUseCase(activeModelProvider, JTokkitTokenCounter),
                    committedInferencePrompts = committedInferencePrompts,
                    committedInferenceTranscripts = committedInferenceTranscripts,
                    telemetryEventPort = telemetryEventPort,
                    deviceEnvironmentRepository = deviceEnvironmentRepository,
                    searchToolsHostCoordinator =
                        SearchToolsHostCoordinator(
                            embeddingEngine = embeddingEnginePort,
                            toolSearchResolver = toolSearchResolverPort,
                            embeddingCache = toolSearchEmbeddingCache,
                        ),
                    monotonicToolActivation = monotonicToolActivation,
                    compactionSummarizer = compactionSummarizer,
                    deviceMemoryProbe = deviceMemoryProbe,
                    outboundToolConfirmationPort = outboundToolConfirmationPort,
                    cacSessionLifecycle = cacSessionLifecyclePort,
                )
            } else {
                service
            }

        private data class ApiAssignmentMismatch(
            val errorType: OperationErrorType,
            val logMessage: String,
            val userMessage: String,
        )

        private fun describeApiAssignmentMismatch(
            modelType: ModelType,
            apiConfigId: ApiModelConfigurationId,
            apiConfig: ApiModelConfiguration?,
            apiCreds: ApiCredentials?,
            apiKey: String?,
        ): ApiAssignmentMismatch {
            val detail =
                "modelType=$modelType apiConfigId=${apiConfigId.value} " +
                    "configPresent=${apiConfig != null} credsPresent=${apiCreds != null} " +
                    "provider=${apiCreds?.provider?.name ?: "none"} keyPresent=${apiKey != null}"
            return when {
                apiConfig == null ->
                    ApiAssignmentMismatch(
                        errorType = OperationErrorType.RESOURCE_NOT_FOUND,
                        logMessage = "Assignment mismatch: API configuration missing ($detail)",
                        userMessage = "Assigned API model configuration for $modelType could not be found.",
                    )
                apiCreds == null ->
                    ApiAssignmentMismatch(
                        errorType = OperationErrorType.RESOURCE_NOT_FOUND,
                        logMessage = "Assignment mismatch: API credentials missing ($detail)",
                        userMessage = "Assigned API credentials for $modelType could not be found.",
                    )
                else ->
                    ApiAssignmentMismatch(
                        errorType = OperationErrorType.AUTH_UNAUTHENTICATED,
                        logMessage = "Assignment mismatch: API key missing ($detail)",
                        userMessage =
                            "API key is missing for $modelType (${apiCreds.provider.displayName}). " +
                                "Re-enter your API key in Settings.",
                    )
            }
        }

        private suspend fun emitAssignmentMismatchTelemetry(mismatch: ApiAssignmentMismatch) {
            try {
                telemetryEventPort.emitOperationOutcome(
                    OperationOutcome(
                        eventId = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        operationName = "inference.assignment_resolve",
                        outcome = OperationOutcomeKind.FAILURE,
                        failureClass = FailureClassification.EXCEPTIONAL,
                        errorType = mismatch.errorType,
                        errorMessage = mismatch.logMessage,
                        isTerminal = true,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
                // Telemetry persistence failure must never mask the primary configuration error.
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

        private fun createApiIdentity(
            modelType: ModelType,
            apiConfig: ApiModelConfiguration,
            apiCredentials: ApiCredentials,
            apiKey: String,
            requestHeaders: Map<String, String>,
            resolvedBaseUrl: String?,
        ): ServiceIdentity.Api =
            ServiceIdentity.Api(
                modelType = modelType,
                configId = apiConfig.id,
                credentialsId = apiCredentials.id,
                provider = apiCredentials.provider,
                modelId = apiConfig.modelId,
                baseUrl = resolvedBaseUrl,
                reasoningEffort = apiConfig.reasoningEffort?.wireValue,
                openRouterRouting =
                    OpenRouterRoutingIdentity(
                        providerSort = apiConfig.openRouterRouting.providerSort.wireValue,
                        allowFallbacks = apiConfig.openRouterRouting.allowFallbacks,
                        requireParameters = apiConfig.openRouterRouting.requireParameters,
                        dataCollectionPolicy = apiConfig.openRouterRouting.dataCollectionPolicy.wireValue,
                        zeroDataRetention = apiConfig.openRouterRouting.zeroDataRetention,
                        preferredProvider = apiConfig.openRouterRouting.preferredProvider,
                    ),
                googleApiVersion =
                    if (apiCredentials.provider == ApiProvider.GOOGLE) {
                        GEMINI_API_VERSION
                    } else {
                        null
                    },
                headersHash =
                    requestHeaders.entries
                        .sortedBy { it.key.lowercase() }
                        .joinToString(separator = ",") { (key, value) -> "$key=$value" }
                        .sha256Hex(),
                apiKeyHash = apiKey.sha256Hex(),
            )

        private fun String.sha256Hex(): String {
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        }

        private fun buildRequestHeaders(
            provider: ApiProvider,
            customHeaders: Map<String, String>,
        ): Map<String, String> {
            val normalizedCustomHeaders =
                customHeaders
                    .filterValues { it.isNotBlank() }
            if (provider != ApiProvider.OPENROUTER) {
                return normalizedCustomHeaders
            }

            val openRouterDefaults =
                mapOf(
                    "HTTP-Referer" to "android-app://${openRouterAppInfo.packageName}",
                    "X-OpenRouter-Title" to openRouterAppTitle(),
                )
            return openRouterDefaults + normalizedCustomHeaders
        }

        private fun openRouterAppTitle(): String {
            val ascii =
                openRouterAppInfo.label
                    .map { character ->
                        if (character.code in HTTP_HEADER_ASCII_MIN..HTTP_HEADER_ASCII_MAX) character else '?'
                    }.joinToString("")
                    .trim()
                    .take(OPENROUTER_TITLE_MAX_LENGTH)
            return ascii.ifBlank { "Enclave" }
        }
    }

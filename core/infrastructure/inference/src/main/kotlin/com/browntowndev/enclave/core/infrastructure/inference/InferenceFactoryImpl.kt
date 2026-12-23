package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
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
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.isByokVaultProxyEligible
import com.browntowndev.enclave.domain.model.config.isByokVaulted
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
        private val entitlementPort: EntitlementPort = AlwaysEntitledEntitlementPort,
        private val modelIntegrityVerifier: ModelFileIntegrityVerifierPort,
        private val providedTokenPort: ProvidedInferenceTokenPort,
        private val providedEndpointPort: ProvidedEndpointsPort,
        private val providedHttpClient: okhttp3.OkHttpClient,
        private val cryptoManager: CryptoManagerPort? = null,
    ) : InferenceFactoryPort {
        companion object {
            private const val TAG = "InferenceFactory"
        }

        // The cache creates and owns its maps and the mutex guarding them;
        // the factory holds only the cache instance.
        private val activeCache = ActiveServiceCache()

        private val apiAssignmentResolver =
            ApiAssignmentResolver(
                apiModelRepository = apiModelRepository,
                apiKeyProvider = apiKeyProvider,
                loggingPort = loggingPort,
                telemetryEventPort = telemetryEventPort,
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
                    ),
            )

        internal val apiServiceBuilder =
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
                rustLoopWrapperFactory = rustLoopWrapperFactory,
            )

        private val apiServiceRegistry =
            ApiServiceRegistry(
                cache = activeCache,
                apiServiceBuilder = apiServiceBuilder,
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
                rustLoopWrapperFactory = rustLoopWrapperFactory,
            )

        private val providedServiceResolver =
            ProvidedInferenceServiceResolver(
                cache = activeCache,
                tokenPort = providedTokenPort,
                endpointPort = providedEndpointPort,
                httpClient = providedHttpClient,
                loggingPort = loggingPort,
                rustLoopWrapperFactory = rustLoopWrapperFactory,
            )

        private val localServiceResolver =
            LocalInferenceServiceResolver(
                localModelRepository = localModelRepository,
                defaultModelRepository = defaultModelRepository,
                apiAssignmentResolver = apiAssignmentResolver,
                cache = activeCache,
                apiServiceRegistry = apiServiceRegistry,
                localLlamaServiceFactory = localLlamaServiceFactory,
                resolveOrCreateVaultedService = ::resolveOrCreateVaultedService,
            )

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
                        if (defaultAssignment?.source == ModelSource.PROVIDED) {
                            providedServiceResolver.resolveOrCreateProvidedService(modelType, defaultAssignment)
                        } else {
                            localServiceResolver.resolveService(modelType, defaultAssignment)
                        }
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
                // Provided is network inference through the proxy, under the
                // same lock family as BYOK (never the on-device engine lock).
                defaultAssignment?.source == ModelSource.PROVIDED -> InferenceType.BYOK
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

        /**
         * By-config resolution result. Exactly one build path applies:
         * vaulted rows carry [vaultCredentialId] (and a null [apiKey]) and
         * build the BYOK proxy service directly; device-key rows carry the
         * resolved [apiKey] and build through [ApiInferenceServiceBuilder].
         */
        private data class ResolvedApiInputs(
            val apiConfig: ApiModelConfiguration,
            val apiCreds: ApiCredentials,
            val apiKey: String?,
            val requestHeaders: Map<String, String>,
            val resolvedBaseUrl: String?,
            val vaultCredentialId: String? = null,
        )

        private fun buildVaultedProxyService(inputs: ResolvedApiInputs): ByokProxyInferenceServiceImpl =
            ByokProxyInferenceServiceImpl(
                vaultCredentialId = requireNotNull(inputs.vaultCredentialId) { "Vaulted inputs must carry a vault credential id" },
                provider = inputs.apiCreds.provider,
                modelId = inputs.apiConfig.modelId,
                modelType = ModelType.MAIN,
                tokenPort = providedTokenPort,
                endpointPort = providedEndpointPort,
                loggingPort = loggingPort,
                okHttpClient = providedHttpClient,
            )

        private suspend fun resolveRawServiceForApiConfig(configId: ApiModelConfigurationId): RustCompatibleInferenceService {
            val inputs = resolveApiInputsForConfig(configId)
            if (inputs.vaultCredentialId != null) {
                return buildVaultedProxyService(inputs)
            }
            return apiServiceBuilder.buildUncachedApiService(
                apiConfig = inputs.apiConfig,
                apiCreds = inputs.apiCreds,
                apiKey = requireNotNull(inputs.apiKey) { "Device-key inputs must carry an apiKey" },
                requestHeaders = inputs.requestHeaders,
                resolvedBaseUrl = inputs.resolvedBaseUrl,
                modelType = ModelType.MAIN,
            ) as RustCompatibleInferenceService
        }

        private suspend fun resolveWrappedApiServiceForConfig(configId: ApiModelConfigurationId): LlmInferencePort {
            // Chat override ("Other") drives the service via sendPrompt, so it needs the
            // RustLoopInferenceService wrapper (the raw SDK services intentionally throw on
            // sendPrompt). This mirrors the wrap applied by the slot resolution paths:
            // the builder builds the raw service, then wraps it.
            val inputs = resolveApiInputsForConfig(configId)
            if (inputs.vaultCredentialId != null) {
                return rustLoopWrapperFactory.wrapWithRustLoop(
                    service = buildVaultedProxyService(inputs),
                    provider = inputs.apiCreds.provider.name,
                    modelType = ModelType.MAIN,
                )
            }
            return apiServiceBuilder.buildWrappedApiService(
                apiConfig = inputs.apiConfig,
                apiCreds = inputs.apiCreds,
                apiKey = requireNotNull(inputs.apiKey) { "Device-key inputs must carry an apiKey" },
                requestHeaders = inputs.requestHeaders,
                resolvedBaseUrl = inputs.resolvedBaseUrl,
                modelType = ModelType.MAIN,
            )
        }

        /**
         * Shared lookup for both by-config entry points: resolves the config, its
         * credentials, and the API key, plus normalized headers and base URL.
         * Callers delegate to [ApiInferenceServiceBuilder]'s raw or wrapped
         * per-family build based on how they drive inference.
         *
         * Vaulted credentials (ENC-1159) branch before the device-key
         * lookup, mirroring [ApiAssignmentResolver]: proxy-eligible rows
         * build the BYOK proxy service; vaulted-but-unsupported providers
         * fail with a dedicated typed mismatch, never the generic
         * "No API key for alias=vaulted:..." error.
         */
        private suspend fun resolveApiInputsForConfig(configId: ApiModelConfigurationId): ResolvedApiInputs {
            val apiConfig =
                apiModelRepository.getConfigurationById(configId)
                    ?: throw InferenceModelNotConfiguredException("No model configuration found for id=$configId")
            val apiCreds =
                apiModelRepository.getCredentialsById(apiConfig.apiCredentialsId)
                    ?: throw InferenceModelNotConfiguredException("No credentials for config id=$configId")
            if (apiCreds.isByokVaulted) {
                if (!apiCreds.isByokVaultProxyEligible) {
                    throw InferenceModelNotConfiguredException(
                        "${apiCreds.provider.displayName} credentials in the BYOK vault cannot be used for chat yet: " +
                            "vault proxy chat is not supported for this provider.",
                    )
                }
                val vaultCredentialId =
                    requireNotNull(apiCreds.byokVaultCredentialId) {
                        "Vaulted credential must carry a vault credential id"
                    }
                // Vaulted rows never touch the device key store; callers
                // build the BYOK proxy service from vaultCredentialId.
                return ResolvedApiInputs(
                    apiConfig = apiConfig,
                    apiCreds = apiCreds,
                    apiKey = null,
                    requestHeaders = emptyMap(),
                    resolvedBaseUrl = null,
                    vaultCredentialId = vaultCredentialId,
                )
            }
            val apiKey =
                apiKeyProvider.getApiKey(apiCreds.credentialAlias)
                    ?: throw InferenceModelNotConfiguredException("No API key for alias=${apiCreds.credentialAlias}")

            val requestHeaders = apiServiceBuilder.buildRequestHeaders(apiCreds.provider, apiConfig.customHeaders)
            val resolvedBaseUrl = apiCreds.baseUrl?.takeIf { it.isNotBlank() } ?: apiCreds.provider.defaultBaseUrl()

            return ResolvedApiInputs(
                apiConfig = apiConfig,
                apiCreds = apiCreds,
                apiKey = apiKey,
                requestHeaders = requestHeaders,
                resolvedBaseUrl = resolvedBaseUrl,
            )
        }


        // ENC-356 F4: synchronous decryptor for encrypted-at-rest chat images on
        // the cloud path; null when no crypto port is wired (tests), in which case
        // mappers refuse encrypted files loudly instead of sending ciphertext.
        private fun mediaDecryptor(): ((ByteArray) -> ByteArray?)? {
            val manager = cryptoManager ?: return null
            val cipher = EncryptedMediaFileCipher(manager)
            return { stored -> (cipher.decryptStored(stored) as? MediaFileReadResult.Ok)?.bytes }
        }
        /**
         * Vaulted API service (ENC-1159): same assignment/cache/Rust-loop
         * discipline as ApiServiceRegistry.resolveOrCreate, but the service talks
         * to the BYOK proxy with the vault credential id instead of a
         * device-held key. The identity key material is the explicit
         * `vaulted:<vaultCredentialId>` marker, so rotating the vault
         * credential (cred-1 → cred-2 on the same row/config) changes the
         * identity and invalidates the cached service.
         */
        private suspend fun resolveOrCreateVaultedService(
            modelType: ModelType,
            resolved: ApiAssignmentResolution.Vaulted,
        ): LlmInferencePort =
            resolveOrCreateCachedApiService(
                modelType = modelType,
                apiConfig = resolved.apiConfig,
                apiCreds = resolved.apiCreds,
                identityKeyMaterial = "vaulted:${resolved.vaultCredentialId}",
            ) { _, _ ->
                ByokProxyInferenceServiceImpl(
                    vaultCredentialId = resolved.vaultCredentialId,
                    provider = resolved.apiCreds.provider,
                    modelId = resolved.apiConfig.modelId,
                    modelType = modelType,
                    tokenPort = providedTokenPort,
                    endpointPort = providedEndpointPort,
                    loggingPort = loggingPort,
                    okHttpClient = providedHttpClient,
                )
            }

        /**
         * The cached vaulted-API-service path (ENC-1159): identity, cache
         * reuse/eviction, and Rust-loop wrapping mirroring the direct
         * device-key path in [ApiServiceRegistry.resolveOrCreate]. The
         * identity key material is the explicit `vaulted:<id>` marker.
         */
        private suspend fun resolveOrCreateCachedApiService(
            modelType: ModelType,
            apiConfig: ApiModelConfiguration,
            apiCreds: ApiCredentials,
            identityKeyMaterial: String,
            build: (requestHeaders: Map<String, String>, resolvedBaseUrl: String?) -> LlmInferencePort,
        ): LlmInferencePort {
            val requestHeaders = apiServiceBuilder.buildRequestHeaders(apiCreds.provider, apiConfig.customHeaders)
            val resolvedBaseUrl = apiCreds.baseUrl?.takeIf { it.isNotBlank() } ?: apiCreds.provider.defaultBaseUrl()
            val requestedIdentity =
                apiServiceBuilder.createApiIdentity(
                    modelType = modelType,
                    apiConfig = apiConfig,
                    apiCredentials = apiCreds,
                    apiKey = identityKeyMaterial,
                    requestHeaders = requestHeaders,
                    resolvedBaseUrl = resolvedBaseUrl,
                )

            return activeCache.withLock {
                if (activeCache.identityFor(modelType) == requestedIdentity) {
                    return@withLock requireNotNull(activeCache.serviceFor(modelType)) {
                        "Active service for $modelType was checked present above"
                    }
                }

                activeCache.removeServiceFor(modelType)

                val newService = build(requestHeaders, resolvedBaseUrl)

                val finalService = rustLoopWrapperFactory.wrapWithRustLoop(newService, apiCreds.provider.name, modelType)
                activeCache.store(modelType, requestedIdentity, finalService)
                return@withLock finalService
            }
        }

    }

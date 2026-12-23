package com.browntowndev.enclave.core.infrastructure.inference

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
@Suppress("LongParameterList", "LongMethod", "LargeClass", "ThrowsCount")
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
         * By-config resolution result (ENC-1165): only vaulted rows
         * resolve, carrying [vaultCredentialId]; every caller builds the
         * BYOK proxy service from these inputs.
         */
        private data class ResolvedApiInputs(
            val apiConfig: ApiModelConfiguration,
            val apiCreds: ApiCredentials,
            val vaultCredentialId: String,
        )

        private fun buildVaultedProxyService(inputs: ResolvedApiInputs): ByokProxyInferenceServiceImpl =
            ByokProxyInferenceServiceImpl(
                vaultCredentialId = inputs.vaultCredentialId,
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
            return buildVaultedProxyService(inputs)
        }

        private suspend fun resolveWrappedApiServiceForConfig(configId: ApiModelConfigurationId): LlmInferencePort {
            // Chat override ("Other") drives the service via sendPrompt, so it needs the
            // RustLoopInferenceService wrapper (the raw SDK services intentionally throw on
            // sendPrompt). This mirrors the wrap applied by the slot resolution paths:
            // the raw proxy service is built first, then wrapped.
            val inputs = resolveApiInputsForConfig(configId)
            return rustLoopWrapperFactory.wrapWithRustLoop(
                service = buildVaultedProxyService(inputs),
                provider = inputs.apiCreds.provider.name,
                modelType = ModelType.MAIN,
            )
        }

        /**
         * Shared resolution for both by-config entry points: looks up the
         * config and its credentials, then builds the raw proxy service.
         * Callers decide whether to wrap it in
         * [RustLoopWrapperFactory.wrapWithRustLoop] based on how they drive
         * inference.
         *
         * Vaulted credentials (ENC-1159) build the BYOK proxy service;
         * vaulted-but-unsupported providers and device-key rows fail with
         * a dedicated typed error (ENC-1165: no direct device-key chat).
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
                    vaultCredentialId = vaultCredentialId,
                )
            }
            throw InferenceModelNotConfiguredException(
                "${apiCreds.provider.displayName} credentials must be stored in your BYOK vault to use cloud chat. " +
                    "Re-add the credential in Settings with vault storage.",
            )
        }

        /**
         * Vaulted API service (ENC-1159): the service talks to the BYOK
         * proxy with the vault credential id instead of a device-held
         * key. The identity key material is the explicit
         * `vaulted:<vaultCredentialId>` marker, so rotating the vault
         * credential (cred-1 → cred-2 on the same row/config) changes the
         * identity and invalidates the cached service.
         */
        private suspend fun resolveOrCreateVaultedService(
            modelType: ModelType,
            resolved: ApiAssignmentResolution.Vaulted,
        ): LlmInferencePort {
            val apiConfig = resolved.apiConfig
            val apiCreds = resolved.apiCreds
            val resolvedBaseUrl =
                apiCreds.baseUrl?.takeIf { it.isNotBlank() } ?: apiCreds.provider.defaultBaseUrl()
            val requestedIdentity =
                ServiceIdentity.Api(
                    modelType = modelType,
                    configId = apiConfig.id,
                    credentialsId = apiCreds.id,
                    provider = apiCreds.provider,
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
                    headers = emptyMap(),
                    apiKey = "vaulted:${resolved.vaultCredentialId}",
                )

            return activeCache.withLock {
                if (activeCache.identityFor(modelType) == requestedIdentity) {
                    return@withLock requireNotNull(activeCache.serviceFor(modelType)) {
                        "Active service for $modelType was checked present above"
                    }
                }

                activeCache.removeServiceFor(modelType)

                val newService =
                    ByokProxyInferenceServiceImpl(
                        vaultCredentialId = resolved.vaultCredentialId,
                        provider = apiCreds.provider,
                        modelId = apiConfig.modelId,
                        modelType = modelType,
                        tokenPort = providedTokenPort,
                        endpointPort = providedEndpointPort,
                        loggingPort = loggingPort,
                        okHttpClient = providedHttpClient,
                    )

                val finalService = rustLoopWrapperFactory.wrapWithRustLoop(newService, apiCreds.provider.name, modelType)
                activeCache.store(modelType, requestedIdentity, finalService)
                return@withLock finalService
            }
        }
    }

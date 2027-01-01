package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.isByokVaultProxyEligible
import com.browntowndev.enclave.domain.model.config.isByokVaulted
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ModelType

// ENC-1434 (LongParameterList): mirrors InferenceFactoryImpl's injected BYOK ports at its sole provision site.
@Suppress("LongParameterList")
internal class InferenceFactoryApiResolver(
    private val apiModelRepository: ApiModelPort,
    private val providedTokenPort: ProvidedInferenceTokenPort,
    private val providedEndpointPort: ProvidedEndpointsPort,
    private val telemetry: Telemetry,
    private val providedHttpClient: okhttp3.OkHttpClient,
    private val rustLoopWrapperFactory: RustLoopWrapperFactory,
    private val activeCache: ActiveServiceCache,
) {
    /**
     * By-config resolution result (ENC-1165): only vaulted rows
     * resolve, carrying [vaultCredentialId]; every caller builds the
     * BYOK proxy service from these inputs.
     */
    internal data class ResolvedApiInputs(
        val apiConfig: ApiModelConfiguration,
        val apiCreds: ApiCredentials,
        val vaultCredentialId: String,
    )

    internal fun buildVaultedProxyService(inputs: ResolvedApiInputs): ByokProxyInferenceServiceImpl =
        ByokProxyInferenceServiceImpl(
            identity =
                ByokProxyIdentity(
                    vaultCredentialId = inputs.vaultCredentialId,
                    provider = inputs.apiCreds.provider,
                    modelId = inputs.apiConfig.modelId,
                    modelType = ModelType.MAIN,
                ),
            tokenPort = providedTokenPort,
            endpointPort = providedEndpointPort,
            telemetry = telemetry,
            okHttpClient = providedHttpClient,
            providerBaseUrl =
                inputs.apiCreds.baseUrl?.takeIf { it.isNotBlank() } ?: inputs.apiCreds.provider.defaultBaseUrl(),
        )

    internal suspend fun resolveRawServiceForApiConfig(configId: ApiModelConfigurationId): RustCompatibleInferenceService {
        val inputs = resolveApiInputsForConfig(configId)
        return buildVaultedProxyService(inputs)
    }

    internal suspend fun resolveWrappedApiServiceForConfig(configId: ApiModelConfigurationId): LlmInferencePort {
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

    private fun notConfigured(message: String): Nothing =
        throw InferenceModelNotConfiguredException(message)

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
    internal suspend fun resolveApiInputsForConfig(configId: ApiModelConfigurationId): ResolvedApiInputs {
        val apiConfig =
            apiModelRepository.getConfigurationById(configId)
                ?: notConfigured("No model configuration found for id=$configId")
        val apiCreds =
            apiModelRepository.getCredentialsById(apiConfig.apiCredentialsId)
                ?: notConfigured("No credentials for config id=$configId")
        if (apiCreds.isByokVaulted) {
            if (!apiCreds.isByokVaultProxyEligible) {
                notConfigured(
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
        notConfigured(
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
    internal suspend fun resolveOrCreateVaultedService(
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
                    identity =
                        ByokProxyIdentity(
                            vaultCredentialId = resolved.vaultCredentialId,
                            provider = apiCreds.provider,
                            modelId = apiConfig.modelId,
                            modelType = modelType,
                        ),
                    tokenPort = providedTokenPort,
                    endpointPort = providedEndpointPort,
                    telemetry = telemetry,
                    okHttpClient = providedHttpClient,
                    providerBaseUrl = resolvedBaseUrl,
                )

            val finalService = rustLoopWrapperFactory.wrapWithRustLoop(newService, apiCreds.provider.name, modelType)
            activeCache.store(modelType, requestedIdentity, finalService)
            return@withLock finalService
        }
    }
}

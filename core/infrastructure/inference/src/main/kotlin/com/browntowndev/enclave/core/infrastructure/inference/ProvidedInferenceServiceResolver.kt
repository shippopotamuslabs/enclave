package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.NoopProvidedModelRoutingPort
import com.browntowndev.enclave.application.port.repository.ProvidedModelRoutingPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ModelType
import okhttp3.OkHttpClient

/**
 * Provided resolution for [InferenceFactoryImpl] (ENC-1148), extracted
 * following the [LocalInferenceServiceResolver] pattern: the factory only
 * dispatches on `source == PROVIDED`; this resolver owns Provided service
 * construction, identity, caching (under the shared [ActiveServiceCache]
 * lock), and Rust-loop wrapping. Cache/lock semantics are identical to the
 * former in-factory `resolveOrCreateProvidedService`.
 */
// ENC-1434 (LongParameterList): mirrors the factory's injected provided-service ports at its sole provision site.
@Suppress("LongParameterList")
internal class ProvidedInferenceServiceResolver(
    private val cache: ActiveServiceCache,
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointPort: ProvidedEndpointsPort,
    private val telemetry: Telemetry,
    private val httpClient: OkHttpClient,
    private val rustLoopWrapperFactory: RustLoopWrapperFactory,
    private val providedModelRoutingPort: ProvidedModelRoutingPort = NoopProvidedModelRoutingPort,
    private val decryptImageBytes: ((ByteArray) -> ByteArray?)? = null,
) {
    /**
     * Builds/caches the proxy client for the assignment's catalog model id.
     * Never touches BYOK credentials or on-device engines, and never falls
     * back to either on failure — a missing catalog id is a hard
     * not-configured error. [DefaultModelAssignment]'s init invariant
     * already guarantees a non-blank `providedModelId` for PROVIDED
     * assignments, so there is no `modelId` fallback chain here.
     */
    suspend fun resolveOrCreateProvidedService(
        modelType: ModelType,
        assignment: DefaultModelAssignment,
    ): LlmInferencePort {
        val catalogModelId =
            assignment.providedModelId?.takeIf { it.isNotBlank() }
                ?: throw InferenceModelNotConfiguredException(
                    "Provided model for $modelType requires a catalog model id.",
                )
        val requestedIdentity =
            ServiceIdentity.Provided(modelType = modelType, modelId = catalogModelId)
        return cache.getOrCreate(modelType, requestedIdentity) {
            buildProvidedService(catalogModelId = catalogModelId, modelType = modelType)
        }
    }

    /**
     * Builds a fresh, uncached wrapped Provided service for [catalogModelId].
     * The chat override path uses this so it never evicts a cached on-device
     * service for any slot.
     */
    suspend fun buildProvidedService(
        catalogModelId: String,
        modelType: ModelType,
    ): LlmInferencePort {
        val raw =
            GatewayInferenceServiceImpl(
                identity = GatewayIdentity.Provided,
                modelId = catalogModelId,
                modelType = modelType,
                decryptImageBytes = decryptImageBytes,
                providedModelRoutingPort = providedModelRoutingPort,
                tokenPort = tokenPort,
                endpointPort = endpointPort,
                telemetry = telemetry,
                okHttpClient = httpClient,
            )
        return rustLoopWrapperFactory.wrapWithRustLoop(raw, "PROVIDED", modelType)
    }
}

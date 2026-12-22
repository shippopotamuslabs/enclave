package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceEndpointPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.logging.LoggingPort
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
internal class ProvidedInferenceServiceResolver(
    private val cache: ActiveServiceCache,
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointPort: ProvidedInferenceEndpointPort,
    private val httpClient: OkHttpClient,
    private val loggingPort: LoggingPort,
    private val rustLoopWrapperFactory: RustLoopWrapperFactory,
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
        return cache.withLock {
            if (cache.identityFor(modelType) == requestedIdentity) {
                return@withLock requireNotNull(cache.serviceFor(modelType)) {
                    "Active service for $modelType was checked present above"
                }
            }
            cache.removeServiceFor(modelType)
            val raw =
                ProvidedInferenceServiceImpl(
                    catalogModelId = catalogModelId,
                    modelType = modelType,
                    tokenPort = tokenPort,
                    endpointPort = endpointPort,
                    loggingPort = loggingPort,
                    okHttpClient = httpClient,
                )
            val finalService = rustLoopWrapperFactory.wrapWithRustLoop(raw, "PROVIDED", modelType)
            cache.store(modelType, requestedIdentity, finalService)
            return@withLock finalService
        }
    }
}

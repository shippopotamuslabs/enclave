package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Config-keyed registry for cached BYOK API services (ENC-917), extracted
 * from InferenceFactoryImpl's slot resolution: the registry key is the
 * [ServiceIdentity.Api] built from the resolved config, credentials, API
 * key, normalized headers, and resolved base URL, compared by data-class
 * equality on those raw values. Locking and lifecycle are unchanged from
 * the in-factory version: lookup, replacement (close of the previous
 * service via [ActiveServiceCache.removeServiceFor]), construction,
 * Rust-loop wrapping, and storage all run inside the shared cache lock.
 */
internal class ApiServiceRegistry(
    private val cache: ActiveServiceCache,
    private val apiServiceBuilder: ApiInferenceServiceBuilder,
    private val rustLoopWrapperFactory: RustLoopWrapperFactory,
) {
    suspend fun resolveOrCreate(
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

        return cache.withLock {
            if (cache.identityFor(modelType) == requestedIdentity) {
                return@withLock requireNotNull(cache.serviceFor(modelType)) {
                    "Active service for $modelType was checked present above"
                }
            }

            cache.removeServiceFor(modelType)

            val newService =
                apiServiceBuilder.buildUncachedApiService(
                    apiConfig = apiConfig,
                    apiCreds = apiCreds,
                    apiKey = apiKey,
                    requestHeaders = requestHeaders,
                    resolvedBaseUrl = resolvedBaseUrl,
                    modelType = modelType,
                )

            val finalService = rustLoopWrapperFactory.wrapWithRustLoop(newService, apiCreds.provider.name, modelType)
            cache.store(modelType, requestedIdentity, finalService)
            return@withLock finalService
        }
    }
}

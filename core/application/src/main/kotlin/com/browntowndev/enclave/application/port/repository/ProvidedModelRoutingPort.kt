package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import kotlinx.coroutines.flow.StateFlow

/**
 * Persistence boundary for per-model Provided routing configuration
 * (ENC-1077). [snapshot] is the synchronous read surface for the
 * request path: callers read the current map without suspending,
 * mirroring [ProvidedCatalogPort.snapshot].
 */
interface ProvidedModelRoutingPort {
    /** The current per-model routing configurations, keyed by catalog model id. */
    val snapshot: StateFlow<Map<String, OpenRouterRoutingConfiguration>>

    /** Stores [configuration] for [modelId], replacing any prior value. */
    suspend fun setForModel(
        modelId: String,
        configuration: OpenRouterRoutingConfiguration,
    )

    /** Clears every stored configuration. */
    suspend fun clear()
}

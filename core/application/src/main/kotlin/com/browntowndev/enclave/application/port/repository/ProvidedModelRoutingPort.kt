package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persistence boundary for per-model Provided routing configuration
 * (ENC-1077). [snapshot] is the synchronous read surface for the
 * request path: callers read the current map without suspending,
 * mirroring [ProvidedCatalogPort.snapshot].
 *
 * Model-id normalization is owned by port implementations: each
 * implementation trims [setForModel]'s model id and treats a blank id
 * as a no-op. Callers (use cases, ViewModels) must not duplicate the
 * trim; the fake in `:core:support:testing` mirrors this contract.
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

/**
 * No-op [ProvidedModelRoutingPort] with an empty snapshot (ENC-1077).
 * The constructor default at optional-port construction sites so a
 * missing port behaves exactly like an empty routing table, mirroring
 * [NoopDeviceEnvironmentRepository].
 */
object NoopProvidedModelRoutingPort : ProvidedModelRoutingPort {
    private val emptySnapshot = MutableStateFlow<Map<String, OpenRouterRoutingConfiguration>>(emptyMap())

    override val snapshot: StateFlow<Map<String, OpenRouterRoutingConfiguration>> =
        emptySnapshot.asStateFlow()

    override suspend fun setForModel(
        modelId: String,
        configuration: OpenRouterRoutingConfiguration,
    ) = Unit

    override suspend fun clear() = Unit
}

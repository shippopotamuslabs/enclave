package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.ProvidedModelRoutingPort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory [ProvidedModelRoutingPort] fake mirroring
 * [FakeProvidedCatalogPort] style (ENC-1077). Model-id normalization
 * matches the port contract: trim the id, ignore a blank id.
 */
class FakeProvidedModelRoutingPort(
    initial: Map<String, OpenRouterRoutingConfiguration> = emptyMap(),
) : ProvidedModelRoutingPort {
    private val snapshotFlow = MutableStateFlow(initial)

    override val snapshot: StateFlow<Map<String, OpenRouterRoutingConfiguration>> =
        snapshotFlow.asStateFlow()

    /** When non-null, port operations throw this exception. */
    var failure: Throwable? = null

    override suspend fun setForModel(
        modelId: String,
        configuration: OpenRouterRoutingConfiguration,
    ) {
        failure?.let { throw it }
        val normalizedId = modelId.trim()
        if (normalizedId.isEmpty()) return
        snapshotFlow.update { current -> current + (normalizedId to configuration) }
    }

    override suspend fun clear() {
        failure?.let { throw it }
        snapshotFlow.value = emptyMap()
    }
}

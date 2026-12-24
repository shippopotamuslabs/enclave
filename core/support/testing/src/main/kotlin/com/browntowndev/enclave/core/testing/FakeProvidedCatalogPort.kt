package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * In-memory [ProvidedCatalogPort] fake mirroring [FakeEnabledModelsPort]
 * style (ENC-1042). Test fixtures may carry fake model ids; no production
 * roster lives here.
 */
class FakeProvidedCatalogPort(
    initialRoster: List<ProvidedRosterModel> = emptyList(),
    initialDefaultEnabledModelIds: Set<String> = emptySet(),
) : ProvidedCatalogPort {
    override val roster = MutableStateFlow(initialRoster)
    override val defaultEnabledModelIds = MutableStateFlow(initialDefaultEnabledModelIds)

    /** When non-null, [refresh] throws this exception. */
    var failure: Throwable? = null

    /** Number of [refresh] calls observed. */
    var refreshCalls: Int = 0
        private set

    /** Replaces both snapshots immediately. */
    fun seed(
        newRoster: List<ProvidedRosterModel>,
        newDefaultEnabledModelIds: Set<String> = newRoster.map { it.modelId }.toSet(),
    ) {
        roster.value = newRoster
        defaultEnabledModelIds.value = newDefaultEnabledModelIds
    }

    override suspend fun refresh() {
        refreshCalls += 1
        failure?.let { throw it }
    }
}

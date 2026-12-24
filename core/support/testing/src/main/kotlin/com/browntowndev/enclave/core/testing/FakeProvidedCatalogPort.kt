package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory [ProvidedCatalogPort] fake mirroring [FakeEnabledModelsPort]
 * style (ENC-1042). Test fixtures may carry fake model ids; no production
 * roster lives here.
 */
class FakeProvidedCatalogPort(
    initialRoster: List<ProvidedRosterModel> = emptyList(),
    initialDefaultEnabledModelIds: Set<String> = emptySet(),
) : ProvidedCatalogPort {
    private val snapshotFlow =
        MutableStateFlow(
            ProvidedRosterSnapshot(
                roster = initialRoster,
                defaultEnabledModelIds = initialDefaultEnabledModelIds,
            ),
        )
    override val snapshot: StateFlow<ProvidedRosterSnapshot> = snapshotFlow.asStateFlow()

    /** Number of [refresh] calls observed. */
    var refreshCalls: Int = 0
        private set

    /** When set, the next [refresh] throws it (consumed once). */
    var nextRefreshFailure: Throwable? = null

    /** Replaces the snapshot as if a refresh had just landed new rows. */
    fun updateSnapshot(newSnapshot: ProvidedRosterSnapshot) {
        snapshotFlow.value = newSnapshot
    }

    override suspend fun refresh() {
        refreshCalls += 1
        nextRefreshFailure?.let { failure ->
            nextRefreshFailure = null
            throw failure
        }
    }
}

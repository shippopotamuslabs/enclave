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

    /** When non-null, [refresh] throws this exception. */
    var failure: Throwable? = null

    /** Number of [refresh] calls observed. */
    var refreshCalls: Int = 0
        private set

    /** Replaces the snapshot immediately. */
    fun seed(
        newRoster: List<ProvidedRosterModel>,
        newDefaultEnabledModelIds: Set<String> = newRoster.map { it.modelId }.toSet(),
    ) {
        snapshotFlow.value =
            ProvidedRosterSnapshot(
                roster = newRoster,
                defaultEnabledModelIds = newDefaultEnabledModelIds,
            )
    }

    /** Replaces the snapshot with [newSnapshot] immediately. */
    fun seedSnapshot(newSnapshot: ProvidedRosterSnapshot) {
        snapshotFlow.value = newSnapshot
    }

    override suspend fun refresh() {
        refreshCalls += 1
        failure?.let { throw it }
    }
}

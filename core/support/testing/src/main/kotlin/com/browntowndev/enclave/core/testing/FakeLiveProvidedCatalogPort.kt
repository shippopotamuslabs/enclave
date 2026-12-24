package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory [LiveProvidedCatalogPort] fake (ENC-1043). Starts empty
 * like production (no successful fetch yet) unless seeded; tests push
 * a fetched catalog with [updateCatalog]. [refresh] only records the
 * call — it never changes the catalog on its own, so fallback tests
 * control the merge inputs directly.
 */
class FakeLiveProvidedCatalogPort(
    initialCatalog: List<ProvidedRosterModel> = emptyList(),
) : LiveProvidedCatalogPort {
    private val catalogFlow = MutableStateFlow(initialCatalog)
    override val catalog: StateFlow<List<ProvidedRosterModel>> = catalogFlow.asStateFlow()

    /** Number of [refresh] calls observed. */
    var refreshCalls: Int = 0
        private set

    /** When set, the next [refresh] throws it (consumed once). */
    var nextRefreshFailure: Throwable? = null

    override suspend fun refresh() {
        refreshCalls += 1
        nextRefreshFailure?.let { failure ->
            nextRefreshFailure = null
            throw failure
        }
    }

    /** Number of [clear] calls observed. */
    var clearCalls: Int = 0
        private set

    /** When set, [clear] throws it (after counting the call). */
    var clearFailure: Throwable? = null

    override suspend fun clear() {
        clearCalls += 1
        clearFailure?.let { throw it }
        catalogFlow.value = emptyList()
    }

    /** Resets the recorded call counts so a test can attribute new calls exactly. */
    fun resetCounts() {
        refreshCalls = 0
        clearCalls = 0
    }

    /** Replaces the catalog as if a fetch had just succeeded. */
    fun updateCatalog(models: List<ProvidedRosterModel>) {
        catalogFlow.value = models
    }
}

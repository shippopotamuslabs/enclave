package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogFailureReason
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory [LiveProvidedCatalogPort] fake (ENC-1043, ENC-1081).
 *
 * When [initialCatalog] is non-empty, starts in [ProvidedCatalogLoadState.Loaded];
 * otherwise starts in [initialState] (default [ProvidedCatalogLoadState.Loading]).
 */
class FakeLiveProvidedCatalogPort(
    initialCatalog: List<ProvidedRosterModel> = emptyList(),
    initialState: ProvidedCatalogLoadState =
        if (initialCatalog.isNotEmpty()) {
            ProvidedCatalogLoadState.Loaded(initialCatalog)
        } else {
            ProvidedCatalogLoadState.Loading
        },
) : LiveProvidedCatalogPort {
    private val stateFlow = MutableStateFlow(initialState)
    override val state: StateFlow<ProvidedCatalogLoadState> = stateFlow.asStateFlow()

    private val catalogFlow = MutableStateFlow(initialCatalog)
    override val catalog: StateFlow<List<ProvidedRosterModel>> = catalogFlow.asStateFlow()

    /** Number of [refresh] calls observed. */
    var refreshCalls: Int = 0
        private set

    /** Last `forceRefresh` flag passed to [refresh]. */
    var lastForceRefresh: Boolean = false
        private set

    /** When set, the next [refresh] throws it (consumed once). */
    var nextRefreshFailure: Throwable? = null

    /**
     * When set, the next [refresh] returns it as its outcome without
     * throwing (consumed once), mirroring production: a false outcome
     * keeps a Loaded state Loaded and otherwise records a transport
     * failure (ENC-1075 R2-7).
     */
    var nextRefreshSucceeds: Boolean? = null

    override suspend fun refresh(forceRefresh: Boolean): Boolean {
        refreshCalls += 1
        lastForceRefresh = forceRefresh
        nextRefreshFailure?.let { failure ->
            nextRefreshFailure = null
            throw failure
        }
        val outcome = nextRefreshSucceeds ?: true
        nextRefreshSucceeds = null
        if (!outcome && stateFlow.value !is ProvidedCatalogLoadState.Loaded) {
            stateFlow.value =
                ProvidedCatalogLoadState.Failed(ProvidedCatalogFailureReason.TRANSPORT_FAILURE)
        }
        return outcome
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
        stateFlow.value = ProvidedCatalogLoadState.SignedOut
    }

    /** Resets the recorded call counts so a test can attribute new calls exactly. */
    fun resetCounts() {
        refreshCalls = 0
        clearCalls = 0
    }

    /** Replaces the catalog as if a fetch had just succeeded. */
    fun updateCatalog(
        models: List<ProvidedRosterModel>,
        builtAtMillis: Long? = null,
    ) {
        catalogFlow.value = models
        stateFlow.value = ProvidedCatalogLoadState.Loaded(models, builtAtMillis)
    }

    /** Forces an explicit catalog load state (e.g. Failed, SignedOut, Loading). */
    fun updateState(newState: ProvidedCatalogLoadState) {
        stateFlow.value = newState
        catalogFlow.value = (newState as? ProvidedCatalogLoadState.Loaded)?.models ?: emptyList()
    }
}

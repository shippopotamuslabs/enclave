package com.browntowndev.enclave.application.usecase.provided

import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/**
 * Observes the Provided catalog load state and default-enabled ID set
 * (ENC-1042, ENC-1043, ENC-1081).
 *
 * Remote Config owns ONLY [ProvidedRosterSnapshot.defaultEnabledModelIds]
 * (plus optional `supportsReasoning` enrichment on matching live rows).
 * When the live catalog is not [ProvidedCatalogLoadState.Loaded], the
 * returned [ProvidedRosterSnapshot.roster] is ALWAYS empty — the Remote
 * Config roster is never substituted as a display model list.
 */
class ObserveProvidedRosterUseCase
    @Inject
    constructor(
        private val providedCatalogPort: ProvidedCatalogPort,
        private val liveCatalogPort: LiveProvidedCatalogPort,
    ) {
        private val refreshClaimed = AtomicBoolean(false)

        operator fun invoke(): Flow<ProvidedRosterSnapshot> =
            channelFlow {
                launch { refreshLiveQuietly() }
                combine(providedCatalogPort.snapshot, liveCatalogPort.state) { rosterSnapshot, liveState ->
                    mergeProvidedCatalog(rosterSnapshot, liveState)
                }.collect { send(it) }
            }

        /**
         * Observes the merged snapshot without triggering a refresh
         * (ENC-1077 detail screen: zero fetches on open).
         */
        fun observeCurrent(): Flow<ProvidedRosterSnapshot> =
            combine(providedCatalogPort.snapshot, liveCatalogPort.state) { rosterSnapshot, liveState ->
                mergeProvidedCatalog(rosterSnapshot, liveState)
            }

        /** The current merged snapshot without collecting the flow. */
        fun current(): ProvidedRosterSnapshot =
            mergeProvidedCatalog(providedCatalogPort.snapshot.value, liveCatalogPort.state.value)

        /**
         * Refreshes Remote Config defaults once and the live catalog on every call.
         * When [forceRefresh] is true, asks the server to rebuild subject to its
         * freshness floor (ENC-1082). Returns the live fetch outcome
         * (ENC-1075 R2-7); background paths ([start], [refreshLiveQuietly],
         * [invoke]) ignore it and stay silent.
         */
        suspend fun refresh(forceRefresh: Boolean = false): Boolean {
            if (refreshClaimed.compareAndSet(false, true)) {
                try {
                    providedCatalogPort.refresh()
                } catch (error: CancellationException) {
                    refreshClaimed.set(false)
                    throw error
                } catch (_: Throwable) {
                    refreshClaimed.set(false)
                }
            }
            return liveCatalogPort.refresh(forceRefresh = forceRefresh)
        }

        /** Startup trigger: launches [refresh] in [scope]. */
        fun start(scope: CoroutineScope) {
            scope.launch { refresh() }
        }

        private suspend fun refreshLiveQuietly() {
            try {
                liveCatalogPort.refresh()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                // Background refresh failures are surfaced through liveCatalogPort.state.
            }
        }
    }

/**
 * Combines Remote Config defaults with the explicit live catalog load state
 * (ENC-1081). Never substitutes the Remote Config roster when the live fetch
 * is loading, signed out, or failed.
 */
internal fun mergeProvidedCatalog(
    rosterSnapshot: ProvidedRosterSnapshot,
    liveState: ProvidedCatalogLoadState,
): ProvidedRosterSnapshot {
    if (liveState !is ProvidedCatalogLoadState.Loaded) {
        return ProvidedRosterSnapshot(
            roster = emptyList(),
            defaultEnabledModelIds = rosterSnapshot.defaultEnabledModelIds,
            catalogState = liveState,
        )
    }
    val rosterById = rosterSnapshot.roster.associateBy(ProvidedRosterModel::modelId)
    val merged =
        liveState.models.map { live ->
            val rosterRow = rosterById[live.modelId]
            if (rosterRow?.supportsReasoning == true && !live.supportsReasoning) {
                live.copy(supportsReasoning = true)
            } else {
                live
            }
        }
    return ProvidedRosterSnapshot(
        roster = merged,
        defaultEnabledModelIds = rosterSnapshot.defaultEnabledModelIds,
        catalogState =
            ProvidedCatalogLoadState.Loaded(
                models = merged,
                builtAtMillis = liveState.builtAtMillis,
                trendingModelIds = liveState.trendingModelIds,
            ),
    )
}

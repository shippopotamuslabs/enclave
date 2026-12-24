package com.browntowndev.enclave.application.usecase.provided

import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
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
 * Observes the Provided catalog and default-enabled set (ENC-1042,
 * ENC-1043).
 *
 * This is the single merge point: the roster is the live catalog from
 * [LiveProvidedCatalogPort] once any fetch has succeeded, otherwise
 * the Remote Config roster from [ProvidedCatalogPort]. The
 * default-enabled set always comes from the Remote Config snapshot,
 * so seeded allowlists keep their meaning when the live catalog
 * grows: previously unseen models stay disabled for seeded users,
 * and unseeded users get `defaultEnabledModelIds` intersected with
 * the live catalog at each consumer.
 *
 * Refresh triggers (ENC-1043 R1): app startup calls [start] from
 * `EnclaveApplication`, `SettingsViewModel` init calls [start] on
 * entry, and collecting the merged flow fires one background live
 * refresh. The first emission never waits for it. Signed-out users
 * keep the Remote Config fallback because the live fetch keeps its
 * prior (empty) catalog.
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
                combine(providedCatalogPort.snapshot, liveCatalogPort.catalog) { rosterSnapshot, liveCatalog ->
                    mergeProvidedCatalog(rosterSnapshot, liveCatalog)
                }.collect { send(it) }
            }

        /** The current merged snapshot without collecting the flow. */
        fun current(): ProvidedRosterSnapshot =
            mergeProvidedCatalog(providedCatalogPort.snapshot.value, liveCatalogPort.catalog.value)

        /**
         * Refreshes the roster from Remote Config exactly once
         * (ENC-1042 R4) and the live catalog on every call: the RC
         * guard lives here, so a direct [refresh], a later [start],
         * and collection-triggered refreshes share the single RC
         * fetch while the live catalog stays fresh per call
         * (subject to the production port's dedupe and cooldown).
         * A cancelled or failed RC fetch releases the claim so a
         * later call can retry (ENC-1043 R1, R2); a non-cancellation
         * RC failure still falls through to the live refresh for
         * that call instead of skipping it. The reset covers any
         * [Throwable] (ENC-1043 R3), including non-Exception errors
         * a Remote Config client can raise, so the claim never
         * sticks after a failed fetch.
         */
        suspend fun refresh() {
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
            liveCatalogPort.refresh()
        }

        /**
         * Startup trigger (ENC-1042): launches [refresh] in [scope].
         * `EnclaveApplication` calls this once on the normal app path,
         * after the bundled defaults have seeded the snapshot.
         * Settings likewise calls it on entry so a later visit
         * re-checks the live catalog (server-cached for five minutes).
         */
        fun start(scope: CoroutineScope) {
            scope.launch { refresh() }
        }

        private suspend fun refreshLiveQuietly() {
            try {
                liveCatalogPort.refresh()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                // A background trigger must never crash collection;
                // the merged snapshot keeps the prior catalog. The
                // catch covers any Throwable (ENC-1043 R4), including
                // non-Exception errors a live client can raise.
            }
        }
    }

/**
 * The one catalog merge (ENC-1043): live rows win when the live
 * catalog is non-empty; the default-enabled set always comes from
 * the Remote Config snapshot. Live rows carry no reasoning flag
 * (the endpoint sends none today), so a live row inherits
 * `supportsReasoning` from the Remote Config row of the same model
 * id when present (ENC-1043 R1).
 */
internal fun mergeProvidedCatalog(
    rosterSnapshot: ProvidedRosterSnapshot,
    liveCatalog: List<ProvidedRosterModel>,
): ProvidedRosterSnapshot {
    if (liveCatalog.isEmpty()) {
        return rosterSnapshot
    }
    val rosterById = rosterSnapshot.roster.associateBy(ProvidedRosterModel::modelId)
    val merged =
        liveCatalog.map { live ->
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
    )
}

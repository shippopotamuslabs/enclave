package com.browntowndev.enclave.application.usecase.provided

import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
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
 * Collecting the flow fires one live refresh in the background
 * (the server caches for five minutes, and the production port
 * dedupes concurrent calls); the first emission never waits for it.
 * Signed-out users keep the Remote Config fallback because the live
 * fetch keeps its prior (empty) catalog.
 */
class ObserveProvidedRosterUseCase
    @Inject
    constructor(
        private val providedCatalogPort: ProvidedCatalogPort,
        private val liveCatalogPort: LiveProvidedCatalogPort,
    ) {
        /**
         * Roster-only construction for callers (mostly tests) that
         * exercise the Remote Config fallback: the live catalog stays
         * permanently empty, so every snapshot is the roster snapshot.
         */
        constructor(providedCatalogPort: ProvidedCatalogPort) : this(
            providedCatalogPort,
            EmptyLiveProvidedCatalogPort,
        )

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
         * fetch while the live catalog stays fresh per call.
         */
        suspend fun refresh() {
            if (refreshClaimed.compareAndSet(false, true)) {
                providedCatalogPort.refresh()
            }
            liveCatalogPort.refresh()
        }

        /** Refreshes only the live catalog (settings-entry trigger). */
        suspend fun refreshLive() {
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
            } catch (_: Exception) {
                // A background trigger must never crash collection;
                // the merged snapshot keeps the prior catalog.
                Unit
            }
        }
    }

/**
 * The one catalog merge (ENC-1043): live rows win when the live
 * catalog is non-empty; the default-enabled set always comes from
 * the Remote Config snapshot.
 */
internal fun mergeProvidedCatalog(
    rosterSnapshot: ProvidedRosterSnapshot,
    liveCatalog: List<ProvidedRosterModel>,
): ProvidedRosterSnapshot =
    ProvidedRosterSnapshot(
        roster = liveCatalog.ifEmpty { rosterSnapshot.roster },
        defaultEnabledModelIds = rosterSnapshot.defaultEnabledModelIds,
    )

/** Permanent-empty live port behind the roster-only constructor. */
private object EmptyLiveProvidedCatalogPort : LiveProvidedCatalogPort {
    override val catalog: StateFlow<List<ProvidedRosterModel>> =
        kotlinx.coroutines.flow.MutableStateFlow(emptyList())

    override suspend fun refresh() = Unit

    override suspend fun clear() = Unit
}

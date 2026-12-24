package com.browntowndev.enclave.application.usecase.provided

import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/**
 * Observes the Provided roster and default-enabled set (ENC-1042).
 *
 * ENC-1043 seam: the live-catalog surface will merge its rows into
 * this snapshot here, so consumers keep reading one roster source.
 */
class ObserveProvidedRosterUseCase
    @Inject
    constructor(
        private val providedCatalogPort: ProvidedCatalogPort,
    ) {
        private val started = AtomicBoolean(false)
        operator fun invoke(): Flow<ProvidedRosterSnapshot> = providedCatalogPort.snapshot

        /** The current snapshot without collecting the flow. */
        fun current(): ProvidedRosterSnapshot = providedCatalogPort.snapshot.value

        /** Refreshes the roster from Remote Config. */
        suspend fun refresh() {
            providedCatalogPort.refresh()
        }

        /**
         * Startup trigger (ENC-1042): launches exactly one [refresh]
         * in [scope]. `EnclaveApplication` calls this once on the
         * normal app path, after the bundled defaults have seeded
         * the snapshot, so later screens and turns never refetch.
         */
        fun start(scope: CoroutineScope) {
            if (!started.compareAndSet(false, true)) {
                return
            }
            scope.launch { refresh() }
        }
    }

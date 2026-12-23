package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Serializes cross-store checks and writes between the DataStore allowlist
 * ([EnabledModelsPort]) and Room slot assignments (`DefaultModelPort`).
 *
 * [withLock] passes the injected [EnabledModelsPort] itself as the receiver,
 * so the one shared mutex always covers the Room slot check and the DataStore
 * write as a single critical section. Callers that only observe the allowlist
 * (`observeState`, `getState`/`isEnabled` reads) use the port directly without
 * this lock, unchanged.
 *
 * Known gap: the Firestore sync path bypasses this guard. `DefaultModelSyncHandler`
 * writes `PROVIDED` rows to Room without the allowlist check, and the sync
 * applier/reconciler already run inside `database.withTransaction`, so taking
 * this mutex there would invert the lock order. Follow-up: ENC-588 / ENC-1035.
 */
@Singleton
class EnabledModelsGuard
    @Inject
    constructor(
        private val enabledModelsPort: EnabledModelsPort,
    ) {
        private val mutex = Mutex()

        /** Executes [block] while holding the cross-store allowlist/assignment lock. */
        suspend fun <T> withLock(block: suspend EnabledModelsPort.() -> T): T =
            mutex.withLock { enabledModelsPort.block() }
    }

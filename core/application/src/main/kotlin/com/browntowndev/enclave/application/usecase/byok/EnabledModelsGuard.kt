package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.SeedEnabledModelsOutcome
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lock-scoped allowlist operations exposed only inside [EnabledModelsGuard.withLock].
 *
 * Callers receive this receiver so the one shared mutex always covers the
 * Room slot check and the DataStore write as a single critical section, and
 * no allowlist mutation can run outside the lock.
 */
class EnabledModelsLockScope(
    private val enabledModelsPort: EnabledModelsPort,
) {
    /** Reads the current persisted allowlist state. */
    suspend fun state(): EnabledModelsState = enabledModelsPort.getState()

    /**
     * Applies [enabled] to an already-validated model id.
     *
     * [unseededBaselineIds] is applied atomically with the toggle when the
     * store is still unseeded; a seeded store ignores it.
     */
    suspend fun setModelEnabled(
        modelId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    ) {
        enabledModelsPort.setModelEnabled(
            modelId = modelId,
            enabled = enabled,
            unseededBaselineIds = unseededBaselineIds,
        )
    }

    /** Seeds the allowlist if unseeded. */
    suspend fun seedIfUnseeded(starterModelIds: Set<String>): SeedEnabledModelsOutcome =
        enabledModelsPort.seedIfUnseeded(starterModelIds)

    /** Clears the persisted allowlist back to the unseeded state. */
    suspend fun clear() {
        enabledModelsPort.clear()
    }
}

/**
 * Serializes cross-store checks and writes between the DataStore allowlist
 * ([EnabledModelsPort]) and Room slot assignments (`DefaultModelPort`).
 *
 * Without this shared mutex, disabling/seeding a model and assigning it to a
 * `PROVIDED` slot could interleave across separate storage engines and leave
 * an actively assigned model disabled.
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
        enabledModelsPort: EnabledModelsPort,
    ) {
        private val mutex = Mutex()
        private val lockScope = EnabledModelsLockScope(enabledModelsPort)

        /** Executes [block] while holding the cross-store allowlist/assignment lock. */
        suspend fun <T> withLock(block: suspend EnabledModelsLockScope.() -> T): T =
            mutex.withLock { lockScope.block() }
    }

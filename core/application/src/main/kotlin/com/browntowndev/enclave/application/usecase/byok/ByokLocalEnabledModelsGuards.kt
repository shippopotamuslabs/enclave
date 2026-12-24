package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.repository.ByokEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Serializes cross-store checks and writes between the BYOK DataStore allowlist
 * ([ByokEnabledModelsPort]) and Room slot assignments (ENC-1045), mirroring
 * [EnabledModelsGuard] for the Provided set without extending it. Readers that
 * only observe use the port directly without this lock.
 */
@Singleton
class ByokEnabledModelsGuard
    @Inject
    constructor(
        private val byokEnabledModelsPort: ByokEnabledModelsPort,
    ) {
        private val mutex = Mutex()

        /** Executes [block] while holding the BYOK allowlist/assignment lock. */
        suspend fun <T> withLock(block: suspend ByokEnabledModelsPort.() -> T): T =
            mutex.withLock { byokEnabledModelsPort.block() }
    }

/**
 * Serializes cross-store checks and writes between the local DataStore allowlist
 * ([LocalEnabledModelsPort]) and Room slot assignments (ENC-1045), mirroring
 * [EnabledModelsGuard] for the Provided set without extending it. Readers that
 * only observe use the port directly without this lock.
 */
@Singleton
class LocalEnabledModelsGuard
    @Inject
    constructor(
        private val localEnabledModelsPort: LocalEnabledModelsPort,
    ) {
        private val mutex = Mutex()

        /** Executes [block] while holding the local allowlist/assignment lock. */
        suspend fun <T> withLock(block: suspend LocalEnabledModelsPort.() -> T): T =
            mutex.withLock { localEnabledModelsPort.block() }
    }

package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.SyncOrchestratorPort
import com.browntowndev.enclave.application.port.repository.SyncProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [SyncOrchestratorPort] fake (ENC-28); start behavior is a test-supplied handler. */
class FakeSyncOrchestrator : SyncOrchestratorPort {
    var syncProgressFlow: Flow<SyncProgress?> = MutableStateFlow(null)
    override val syncProgress: Flow<SyncProgress?>
        get() = syncProgressFlow

    var startHandler: (suspend (Boolean) -> Result<Unit>)? = null
    val startCalls = mutableListOf<Boolean>()
    val awaitCalls = mutableListOf<Boolean>()
    val enqueueCalls = mutableListOf<Boolean>()
    var cancelSyncWorkCallCount = 0

    override fun cancelSyncWork() {
        cancelSyncWorkCallCount++
    }

    override suspend fun enqueueInitialSync(uploadLocalFirst: Boolean) {
        enqueueCalls += uploadLocalFirst
    }

    override suspend fun awaitInitialSync(uploadLocalFirst: Boolean): Result<Unit> {
        awaitCalls += uploadLocalFirst
        return startHandler?.invoke(uploadLocalFirst) ?: Result.success(Unit)
    }

    override suspend fun startInitialSync(uploadLocalFirst: Boolean): Result<Unit> {
        startCalls += uploadLocalFirst
        return awaitInitialSync(uploadLocalFirst)
    }
}

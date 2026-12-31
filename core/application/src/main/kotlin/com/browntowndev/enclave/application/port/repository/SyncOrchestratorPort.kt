package com.browntowndev.enclave.application.port.repository

import kotlinx.coroutines.flow.Flow

interface SyncOrchestratorPort {
    /**
     * Emits the current progress of the initial sync work, if active.
     */
    val syncProgress: Flow<SyncProgress?>

    /**
     * Enqueues initial cloud sync in the background without suspending on completion.
     */
    suspend fun enqueueInitialSync(uploadLocalFirst: Boolean)

    /**
     * Triggers the initial cloud sync. Suspends until complete.
     * Returns success when the sync completes successfully.
     */
    suspend fun startInitialSync(uploadLocalFirst: Boolean): Result<Unit>

    /** Cancels all enqueued and running sync work (ENC-1372). */
    fun cancelSyncWork()
}

data class SyncProgress(
    val fraction: Float?,
    val status: String?,
)

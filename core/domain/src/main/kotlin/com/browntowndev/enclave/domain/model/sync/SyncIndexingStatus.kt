package com.browntowndev.enclave.domain.model.sync

enum class SyncIndexingPhase {
    CLOUD_SYNC,
    EMBEDDING_INDEXING,
}

sealed interface SyncIndexingStatus {
    data object Idle : SyncIndexingStatus

    data class Running(
        val phase: SyncIndexingPhase,
        val appliedCount: Int = 0,
        val totalCount: Int? = null,
        val progressFraction: Float? = null,
    ) : SyncIndexingStatus

    data class Failed(
        val phase: SyncIndexingPhase,
        val reason: String? = null,
    ) : SyncIndexingStatus
}

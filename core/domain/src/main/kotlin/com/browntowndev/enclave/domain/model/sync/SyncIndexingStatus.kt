package com.browntowndev.enclave.domain.model.sync

sealed interface SyncIndexingStatus {
    data object Idle : SyncIndexingStatus

    data class Running(
        val label: String,
        val progressFraction: Float? = null,
    ) : SyncIndexingStatus

    data class Failed(
        val message: String,
    ) : SyncIndexingStatus
}

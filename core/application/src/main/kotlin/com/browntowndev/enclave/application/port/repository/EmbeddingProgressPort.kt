package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import kotlinx.coroutines.flow.StateFlow

interface EmbeddingProgressPort {
    val isReindexing: StateFlow<Boolean>
    val progress: StateFlow<Float>
    val syncIndexingStatus: StateFlow<SyncIndexingStatus>
}

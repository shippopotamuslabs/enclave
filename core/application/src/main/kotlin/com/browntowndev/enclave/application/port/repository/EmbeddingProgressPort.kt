package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import kotlinx.coroutines.flow.StateFlow

interface EmbeddingProgressPort {
    val syncIndexingStatus: StateFlow<SyncIndexingStatus>
}

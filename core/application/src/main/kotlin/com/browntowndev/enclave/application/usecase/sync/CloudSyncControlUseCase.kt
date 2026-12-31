package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import javax.inject.Inject

/** Thin boundary over cloud-sync lifecycle controls (ENC-651). */
open class CloudSyncControlUseCase
    @Inject
    constructor(
        private val cloudSyncPort: CloudSyncPort,
    ) {
        open fun stopListening() = cloudSyncPort.stopListening()

        open fun triggerSync() = cloudSyncPort.triggerSync()
    }

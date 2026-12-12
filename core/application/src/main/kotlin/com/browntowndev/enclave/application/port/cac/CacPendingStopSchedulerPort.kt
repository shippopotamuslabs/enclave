package com.browntowndev.enclave.application.port.cac

/**
 * Enqueues deferred CAC session stops left as tombstones by the lifecycle
 * service (ENC-388). Implemented in :core:infrastructure:data over WorkManager.
 */
interface CacPendingStopSchedulerPort {
    fun enqueue(chatId: String)
}

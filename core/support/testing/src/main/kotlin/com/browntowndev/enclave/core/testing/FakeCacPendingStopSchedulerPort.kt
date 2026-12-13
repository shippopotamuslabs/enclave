package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacPendingStopSchedulerPort

/** Records deferred-stop enqueues for CAC lifecycle tests (ENC-388). */
class FakeCacPendingStopSchedulerPort : CacPendingStopSchedulerPort {
    val enqueued = mutableListOf<String>()

    override fun enqueue(chatId: String) {
        enqueued += chatId
    }
}

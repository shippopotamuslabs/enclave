package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort
import javax.inject.Inject

/**
 * Startup scheduling of the periodic CAC idle-session check (ENC-786):
 * the app shell calls this use case instead of holding
 * [CacIdleSessionSchedulerPort] directly.
 */
class ScheduleCacIdleSessionCheckUseCase
    @Inject
    constructor(
        private val cacIdleSessionSchedulerPort: CacIdleSessionSchedulerPort,
    ) {
        operator fun invoke() = cacIdleSessionSchedulerPort.schedulePeriodicCheck()
    }

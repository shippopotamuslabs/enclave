package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.EntitlementPort
import javax.inject.Inject

class RetryEntitlementCheckUseCase
    @Inject
    constructor(
        private val entitlementPort: EntitlementPort,
    ) {
        operator fun invoke(): Unit = entitlementPort.retry()
    }

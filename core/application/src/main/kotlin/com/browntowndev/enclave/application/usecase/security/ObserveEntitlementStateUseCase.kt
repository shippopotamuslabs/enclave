package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

class ObserveEntitlementStateUseCase
    @Inject
    constructor(
        private val entitlementPort: EntitlementPort,
    ) {
        operator fun invoke(): StateFlow<EntitlementState> = entitlementPort.entitlementState
    }

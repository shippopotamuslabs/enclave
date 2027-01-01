package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class ObserveEntitlementStateUseCase
    @Inject
    constructor(
        private val entitlementPort: EntitlementPort,
    ) {
        operator fun invoke(): StateFlow<EntitlementState> = entitlementPort.entitlementState

        /**
         * First settled (non-[EntitlementState.Checking]) entitlement
         * state. Returns the current value immediately when the flow is
         * already settled; suspends while Checking until the port lands
         * a verdict. Cancellation propagates to the caller (ENC-1452).
         */
        suspend fun firstSettled(): EntitlementState =
            invoke().first { it != EntitlementState.Checking }
    }

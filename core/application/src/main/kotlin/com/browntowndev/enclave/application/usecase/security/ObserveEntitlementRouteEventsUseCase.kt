package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveEntitlementRouteEventsUseCase
    @Inject
    constructor(
        private val entitlementPort: EntitlementPort,
    ) {
        operator fun invoke(): Flow<EntitlementRouteTarget> = entitlementPort.routeEvents
    }

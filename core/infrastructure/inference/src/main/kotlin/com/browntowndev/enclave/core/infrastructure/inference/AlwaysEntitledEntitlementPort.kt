package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementDenial
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Test/default stand-in used only when a [RustLoopInferenceService] is
 * constructed without a real [EntitlementPort]. Production wiring always
 * injects the live entitlement port through [InferenceFactoryImpl].
 */
internal object AlwaysEntitledEntitlementPort : EntitlementPort {
    override val entitlementState: StateFlow<EntitlementState> =
        MutableStateFlow(EntitlementState.Entitled())

    override val routeEvents: Flow<EntitlementRouteTarget> = emptyFlow()

    override fun retry(): Unit = Unit

    override fun reportEntitlementDenial(denial: EntitlementDenial): Unit = Unit
}

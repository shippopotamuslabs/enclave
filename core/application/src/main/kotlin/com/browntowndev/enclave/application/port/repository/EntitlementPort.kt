package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.entitlement.EntitlementDenial
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Source of truth for the user's subscription entitlement. The data-layer
 * implementation resolves this via the `checkEntitlement` callable with a
 * bounded timeout and durable cached fallback. Failures never surface as
 * [EntitlementState.NotEntitled].
 */
interface EntitlementPort {
    val entitlementState: StateFlow<EntitlementState>

    /** One-shot downstream routing signals emitted on entitlement denials. */
    val routeEvents: Flow<EntitlementRouteTarget>

    /** Retries the entitlement check for the current signed-in user. */
    fun retry(): Unit

    /** Reports a typed downstream entitlement/auth denial so routing stays consistent. */
    fun reportEntitlementDenial(denial: EntitlementDenial): Unit
}

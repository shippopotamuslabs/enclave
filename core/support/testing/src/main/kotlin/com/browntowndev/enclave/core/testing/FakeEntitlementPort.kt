package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.entitlement.routeForEntitlementError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** In-memory [EntitlementPort] fake. Defaults to [EntitlementState.Checking]. */
class FakeEntitlementPort(
    initialState: EntitlementState = EntitlementState.Checking,
    private val isAuthenticated: () -> Boolean = { true },
) : EntitlementPort {
    private val mutableEntitlementState = MutableStateFlow(initialState)
    override val entitlementState: StateFlow<EntitlementState> = mutableEntitlementState

    private val mutableRouteEvents = MutableSharedFlow<EntitlementRouteTarget>(extraBufferCapacity = 4)
    override val routeEvents: Flow<EntitlementRouteTarget> = mutableRouteEvents

    var retryCount: Int = 0
        private set

    override fun retry() {
        retryCount++
    }

    override fun reportEntitlementError(errorCode: String?) {
        val target = routeForEntitlementError(errorCode, isAuthenticated()) ?: return
        when (target) {
            EntitlementRouteTarget.Subscribe -> mutableEntitlementState.value = EntitlementState.NotEntitled
            EntitlementRouteTarget.SignIn -> mutableEntitlementState.value = EntitlementState.SignedOut
        }
        mutableRouteEvents.tryEmit(target)
    }

    fun setEntitlementState(state: EntitlementState) {
        mutableEntitlementState.value = state
    }

    fun emitRouteEvent(target: EntitlementRouteTarget) {
        mutableRouteEvents.tryEmit(target)
    }
}

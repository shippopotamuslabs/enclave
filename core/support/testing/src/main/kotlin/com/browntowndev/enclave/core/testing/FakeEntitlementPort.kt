package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementDenial
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.entitlement.routeForEntitlementDenial
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * In-memory [EntitlementPort] fake. Defaults to [EntitlementState.SignedOut],
 * matching the production port initial state (ENC-1342). Pass
 * [EntitlementState.Checking] explicitly for transient-state scenarios.
 */
class FakeEntitlementPort(
    initialState: EntitlementState = EntitlementState.SignedOut,
    private val isAuthenticated: () -> Boolean = { true },
) : EntitlementPort {
    private val mutableEntitlementState = MutableStateFlow(initialState)
    override val entitlementState: StateFlow<EntitlementState> = mutableEntitlementState

    private val routeEventChannel = Channel<EntitlementRouteTarget>(Channel.BUFFERED)
    override val routeEvents: Flow<EntitlementRouteTarget> = routeEventChannel.receiveAsFlow()

    var retryCount: Int = 0
        private set

    override fun retry(): Unit {
        retryCount++
    }

    override fun reportEntitlementDenial(denial: EntitlementDenial): Unit {
        val target = routeForEntitlementDenial(denial, isAuthenticated())
        when (target) {
            EntitlementRouteTarget.Subscribe -> mutableEntitlementState.value = EntitlementState.NotEntitled
            EntitlementRouteTarget.SignIn -> mutableEntitlementState.value = EntitlementState.SignedOut
        }
        routeEventChannel.trySend(target)
    }

    fun setEntitlementState(state: EntitlementState) {
        mutableEntitlementState.value = state
    }

    fun emitRouteEvent(target: EntitlementRouteTarget) {
        routeEventChannel.trySend(target)
    }
}

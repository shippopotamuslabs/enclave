package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.decisionTrace
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.GateBlockReason
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import kotlinx.coroutines.flow.StateFlow

/** Session-gate decision traces (ENC-1354) for chooser open and env-load exit. */
internal class CacSessionGateTracer(
    private val uiState: StateFlow<CacSessionUiState>,
    private val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
    private val telemetry: Telemetry,
) {
    suspend fun emitSessionGateTrace(point: DecisionTracePoint) {
        val entitlement = observeEntitlementStateUseCase().value
        val cacAccess = entitlement.toCacAccess()
        if (point == DecisionTracePoint.GATE_ENTRY) {
            telemetry.emitDecisionTraceSafely(
                decisionTrace(
                    point = point,
                    surface = DecisionSurface.SESSION_GATE,
                    entitlementStateKind = entitlement.toTraceKind(),
                    cacAccess = cacAccess,
                    settled = entitlement != EntitlementState.Checking,
                ),
            )
            return
        }
        val chooser = uiState.value.chooser ?: return
        val blockReason =
            when {
                cacAccess != CacAccess.Live -> GateBlockReason.ACCESS_NOT_LIVE
                chooser.isLoadingEnvironments -> GateBlockReason.LOADING
                chooser.step !is CacChooserStepUi.Browse -> GateBlockReason.REPO_PICKER_STEP
                chooser.isStartBlocked -> GateBlockReason.ENVIRONMENT_NOT_PUBLISHED
                chooser.selectedEnvironment.isBlank() -> GateBlockReason.NO_ENVIRONMENT_SELECTED
                else -> null
            }
        telemetry.emitDecisionTraceSafely(
            decisionTrace(
                point = point,
                surface = DecisionSurface.SESSION_GATE,
                entitlementStateKind = entitlement.toTraceKind(),
                cacAccess = cacAccess,
                settled = entitlement != EntitlementState.Checking,
                gateAllowed = blockReason == null,
                gateBlockReason = blockReason,
            ),
        )
    }
}

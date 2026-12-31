package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.telemetry.decisionTrace
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.core.ui.cac.cacRemoteExceptionCopy
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.GateBlockReason
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.handleChatFailure
import kotlinx.coroutines.flow.update

internal suspend fun CacSessionCoordinator.emitSessionGateTrace(point: DecisionTracePoint) {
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
    val chooser = _uiState.value.chooser ?: return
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

internal fun CacSessionCoordinator.applyBindSuccess(
    repo: String,
    row: WorkbenchEnvironmentRowUi,
) {
    _uiState.update { state ->
        val current = state.chooser ?: return@update state
        if (!current.isPickerBindingRepo(repo)) {
            state.copy(chooser = current.clearedPickerBinding())
        } else {
            state.copy(
                chooser =
                    current.toBrowseStep().copy(
                        environments = current.withBoundRow(row),
                        selectedEnvironment = row.name,
                        project = repo,
                        justAddedEnvironment = row.name,
                    ),
            )
        }
    }
}

internal fun CacSessionCoordinator.applyBindFailure(
    repo: String,
    result: CacEnvironmentResult<*>,
) {
    val stillCurrent = _uiState.value.chooser?.isPickerBindingRepo(repo) == true
    _uiState.update { state ->
        val current = state.chooser ?: return@update state
        if (!current.isPickerBindingRepo(repo)) {
            state.copy(chooser = current.clearedPickerBinding())
        } else {
            state.copy(
                chooser =
                    current.withPickerBinding(
                        CacChooserStepUi.RepoPicker.BindState.Failed,
                    ),
            )
        }
    }
    if (stillCurrent && result is CacEnvironmentResult.RemoteFailure) {
        reportBindFailure(result)
    }
}

internal fun CacSessionCoordinator.reportBindFailure(result: CacEnvironmentResult.RemoteFailure) {
    errorHandler.handleChatFailure(
        operationName = ChatOperationNames.CAC_ENVIRONMENT_BIND,
        userMessage = cacRemoteExceptionCopy(result.error),
        cause = result.error,
        devMessage = "Failed to bind CAC environment repo",
    )
}

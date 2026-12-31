package com.browntowndev.enclave.feature.chat.workbench

import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.ui.cac.reportCacFailure
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Mutable state shared by the workbench coordinators (ENC-1377): the UI
 * state flow, one-shot events, the single [activeOperation] guard that
 * serializes every async operation, and the pending revision token the
 * review coordinator hands to approve/publish. Owned by
 * [WorkbenchViewModel]; coordinators receive it and mutate it directly.
 */
internal class WorkbenchSharedState(
    private val observeEntitlementState: ObserveEntitlementStateUseCase,
    private val errorHandler: ViewModelErrorHandler,
) {
    internal val _uiState = MutableStateFlow(WorkbenchUiState())
    internal val _events = Channel<WorkbenchEvent>(Channel.BUFFERED)
    internal var pendingRevisionToken: String? = null
    internal var activeOperation: WorkbenchOperation? = null

    internal fun beginOperation(operation: WorkbenchOperation): Boolean {
        if (activeOperation != null) return false
        activeOperation = operation
        return true
    }

    internal fun endOperation(operation: WorkbenchOperation) {
        if (activeOperation == operation) activeOperation = null
    }

    internal fun isLive(): Boolean = observeEntitlementState().value.toCacAccess() == CacAccess.Live

    internal fun reportRemoteFailure(
        operationName: String,
        label: String,
        error: CacRemoteException,
    ) {
        errorHandler.reportCacFailure(
            operationName,
            label,
            error.toConnectionDiagnostic(),
            OperationErrorType.fromHttpStatus(null),
        )
    }

    internal fun setupStep(): WorkbenchStepUi.Setup =
        _uiState.value.step as? WorkbenchStepUi.Setup ?: WorkbenchStepUi.Setup()
}

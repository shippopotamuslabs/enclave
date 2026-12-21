package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * ENC-1090: records one exceptional failure for a typed CAC failure at the
 * presentation boundary. NOT_CONFIGURED is a missing precondition, not a
 * bug, and stays unreported. The diagnostic and bounded error type ride the
 * dev message and cause — never a raw HTTP code, token or response body.
 */
fun ViewModelErrorHandler.reportCacFailure(
    operationName: String,
    label: String,
    diagnostic: CacConnectionDiagnostic,
    errorType: OperationErrorType,
) {
    if (diagnostic == CacConnectionDiagnostic.NOT_CONFIGURED) return
    val devMessage = "$label: diagnostic=$diagnostic errorType=$errorType"
    handleExceptional(
        operationName = operationName,
        cause = IllegalStateException(devMessage),
        devMessage = devMessage,
        errorType = errorType,
    )
}

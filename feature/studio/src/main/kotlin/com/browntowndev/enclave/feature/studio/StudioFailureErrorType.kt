package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryOrLocalFailureErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * Studio failure error type (ENC-1184): delegates to the shared combined
 * dispatch in :core:presentation:ui — provider/catalog causes keep the
 * discovery mapping, typed local signals map directly, and everything else
 * falls back to the concrete HTTP_5XX bucket so no in-scope site emits
 * UNKNOWN. Mirrors the Settings mapper exactly.
 */
internal fun studioFailureErrorType(cause: Throwable): OperationErrorType =
    discoveryOrLocalFailureErrorType(cause)

/**
 * Direct Studio failure report (ENC-1184): EXPECTED with the mapped type and a
 * bounded devMessage code. A CancellationException cause is dropped at the
 * handler boundary, mirroring the Settings/Chat wrappers; call sites already
 * rethrow cancellation.
 */
internal fun ViewModelErrorHandler.handleStudioFailure(
    operationName: String,
    userMessage: String,
    cause: Throwable,
    devMessage: String,
) {
    handleExpected(
        operationName = operationName,
        userMessage = userMessage,
        cause = cause,
        errorType = studioFailureErrorType(cause),
        devMessage = devMessage,
    )
}

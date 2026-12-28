package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryOrLocalFailureErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * Download failure error type (ENC-1184): delegates to the shared combined
 * dispatch in :core:presentation:ui — provider/catalog causes keep the
 * discovery mapping, typed local signals map directly, and everything else
 * falls back to the concrete HTTP_5XX bucket so no in-scope site emits
 * UNKNOWN. Mirrors the Settings/Studio mappers exactly.
 */
internal fun downloadFailureErrorType(cause: Throwable): OperationErrorType =
    discoveryOrLocalFailureErrorType(cause)

/**
 * Direct Download failure report (ENC-1184): EXPECTED with the mapped type
 * and a bounded devMessage. A CancellationException cause is dropped at the
 * handler boundary, mirroring the Settings/Chat/Studio wrappers.
 */
internal fun ViewModelErrorHandler.handleDownloadFailure(
    operationName: String,
    userMessage: String,
    cause: Throwable,
    devMessage: String,
) {
    handleExpected(
        operationName = operationName,
        userMessage = userMessage,
        cause = cause,
        errorType = downloadFailureErrorType(cause),
        devMessage = devMessage,
    )
}

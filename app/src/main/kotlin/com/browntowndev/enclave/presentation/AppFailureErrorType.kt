package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryOrLocalFailureErrorType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * App-shell failure error type (ENC-1184): delegates to the shared combined
 * dispatch in :core:presentation:ui — provider/catalog causes keep the
 * discovery mapping, typed local signals map directly, and everything else
 * falls back to the concrete HTTP_5XX bucket so no in-scope site emits
 * UNKNOWN. Mirrors the Settings/Studio mappers exactly.
 */
internal fun appFailureErrorType(cause: Throwable): OperationErrorType =
    discoveryOrLocalFailureErrorType(cause)

/**
 * App-scoped launch handler (ENC-1184): binds EXPECTED (unless the caller
 * declares otherwise) plus [appFailureErrorType] in one call, mirroring the
 * Settings/Chat wrappers, so omitting the wiring in the app shell is
 * impossible.
 */
internal fun ViewModelErrorHandler.appCoroutineExceptionHandler(
    operationName: String,
    devMessage: String,
    userMessage: String,
    classification: FailureClassification = FailureClassification.EXPECTED,
): CoroutineExceptionHandler =
    coroutineExceptionHandler(
        operationName = operationName,
        devMessage = devMessage,
        userMessage = userMessage,
        classification = classification,
        errorTypeForCause = ::appFailureErrorType,
    )

/**
 * Direct app exceptional report (ENC-1184): keeps the caller's EXCEPTIONAL
 * judgement (app initialization is critical by design) and adds the mapped
 * type so the site no longer emits UNKNOWN.
 */
internal fun ViewModelErrorHandler.handleAppExceptionalFailure(
    operationName: String,
    cause: Throwable,
    devMessage: String,
    userMessage: String,
) {
    handleExceptional(
        operationName = operationName,
        cause = cause,
        errorType = appFailureErrorType(cause),
        devMessage = devMessage,
        userMessage = userMessage,
    )
}

package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryOrLocalFailureErrorType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * Settings failure error type (ENC-1184): provider/catalog causes keep the discovery
 * mapping; typed local signals map directly; everything else falls back to the concrete
 * HTTP_5XX bucket (same no-generic-bucket rule as discovery) so no in-scope site emits UNKNOWN.
 * Typed network/storage signals delegate to the shared domain table so classifiers cannot drift.
 * Every branch considers the whole cause chain (ENC-1219): a wrapped cause maps by the
 * same branch table as an unwrapped one, so wrapper depth no longer changes the bucket.
 */
internal fun settingsFailureErrorType(cause: Throwable): OperationErrorType =
    discoveryOrLocalFailureErrorType(cause)

/**
 * Settings-scoped launch handler (ENC-1184 fix pass): binds EXPECTED plus
 * [settingsFailureErrorType] in one call, mirroring `handleModelDiscoveryFailure`, so
 * omitting the wiring inside Settings is impossible. Pass a constant mapper for ops
 * whose nature is the type (auth).
 */
internal fun ViewModelErrorHandler.settingsCoroutineExceptionHandler(
    operationName: String,
    devMessage: String,
    userMessage: String,
    classification: FailureClassification = FailureClassification.EXPECTED,
    errorTypeForCause: (Throwable) -> OperationErrorType = ::settingsFailureErrorType,
): CoroutineExceptionHandler =
    coroutineExceptionHandler(
        operationName = operationName,
        devMessage = devMessage,
        userMessage = userMessage,
        classification = classification,
        errorTypeForCause = errorTypeForCause,
    )

/** Direct Settings failure report (ENC-1184 fix pass): EXPECTED with the mapped type and bounded devMessage. */
internal fun ViewModelErrorHandler.handleSettingsFailure(
    operationName: String,
    userMessage: String,
    cause: Throwable,
    devMessage: String,
    errorTypeForCause: (Throwable) -> OperationErrorType = ::settingsFailureErrorType,
) {
    handleExpected(
        operationName = operationName,
        userMessage = userMessage,
        cause = cause,
        errorType = errorTypeForCause(cause),
        devMessage = devMessage,
    )
}

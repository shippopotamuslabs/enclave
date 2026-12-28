package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryFailureErrorType
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.typedSignalOperationErrorType
import kotlinx.coroutines.CoroutineExceptionHandler
import java.io.FileNotFoundException

/**
 * Settings failure error type (ENC-1184): provider/catalog causes keep the discovery
 * mapping; typed local signals map directly; everything else falls back to the concrete
 * HTTP_5XX bucket (same no-generic-bucket rule as discovery) so no in-scope site emits UNKNOWN.
 * Typed network/storage signals delegate to the shared domain table so classifiers cannot drift.
 */
internal fun settingsFailureErrorType(cause: Throwable): OperationErrorType =
    when (cause) {
        is ApiModelCatalogException, is ProvidedInferenceException -> discoveryFailureErrorType(cause)
        is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        is SecurityException -> OperationErrorType.AUTH_UNAUTHENTICATED
        is FileNotFoundException, is NoSuchElementException -> OperationErrorType.RESOURCE_NOT_FOUND
        else -> typedSignalOperationErrorType(cause) ?: OperationErrorType.HTTP_5XX
    }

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

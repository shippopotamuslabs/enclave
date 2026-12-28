package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryFailureErrorType
import com.browntowndev.enclave.core.ui.error.localSignalFailureErrorType
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * Studio failure error type (ENC-1184): provider/catalog causes keep the shared
 * discovery mapping (one home in :core:presentation:ui); typed local signals map
 * directly; everything else falls back to the concrete HTTP_5XX bucket (same
 * no-generic-bucket rule as discovery) so no in-scope site emits UNKNOWN. Typed
 * network/storage signals delegate to the shared domain table so classifiers
 * cannot drift. Mirrors the Settings/Chat mappers exactly.
 */
internal fun studioFailureErrorType(cause: Throwable): OperationErrorType =
    when (cause) {
        is ApiModelCatalogException, is ProvidedInferenceException -> discoveryFailureErrorType(cause)
        else -> localSignalFailureErrorType(cause)
    }

/**
 * Studio-scoped launch handler (ENC-1184): binds [studioFailureErrorType] in one
 * call so omitting the wiring inside Studio is impossible. Classification stays
 * caller-chosen: expected by default.
 */
internal fun ViewModelErrorHandler.studioCoroutineExceptionHandler(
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
        errorTypeForCause = ::studioFailureErrorType,
    )

/**
 * Direct Studio failure report (ENC-1184): EXPECTED with the mapped type and a
 * bounded devMessage code. A [CancellationException] cause emits nothing,
 * mirroring the handler boundary drop (sites already rethrow cancellation; this
 * guards value-routed causes such as Result failures the same way).
 */
internal fun ViewModelErrorHandler.handleStudioFailure(
    operationName: String,
    userMessage: String,
    cause: Throwable,
    devMessage: String,
) {
    if (cause is CancellationException) return
    handleExpected(
        operationName = operationName,
        userMessage = userMessage,
        cause = cause,
        errorType = studioFailureErrorType(cause),
        devMessage = devMessage,
    )
}

package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryOrLocalFailureErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * Onboarding failure error type (ENC-1184): delegates to the shared combined
 * dispatch in :core:presentation:ui — provider/catalog causes keep the
 * discovery mapping, typed local signals map directly, and everything else
 * falls back to the concrete HTTP_5XX bucket so no in-scope site emits
 * UNKNOWN. Mirrors the Settings/Studio mappers exactly.
 */
internal fun onboardingFailureErrorType(cause: Throwable): OperationErrorType =
    discoveryOrLocalFailureErrorType(cause)

/**
 * Direct Onboarding failure report (ENC-1184): EXPECTED with the mapped type
 * and a bounded devMessage. The cause is nullable because completion-save
 * failures arrive as Result exceptions, which may be absent; a missing
 * cause maps to the concrete HTTP_5XX bucket rather than UNKNOWN. A
 * CancellationException cause is dropped at the handler boundary,
 * mirroring the Settings/Chat/Studio wrappers; call sites already rethrow
 * cancellation.
 */
internal fun ViewModelErrorHandler.handleOnboardingFailure(
    operationName: String,
    userMessage: String,
    cause: Throwable?,
    devMessage: String,
) {
    handleExpected(
        operationName = operationName,
        userMessage = userMessage,
        cause = cause,
        errorType = cause?.let(::onboardingFailureErrorType) ?: OperationErrorType.HTTP_5XX,
        devMessage = devMessage,
    )
}

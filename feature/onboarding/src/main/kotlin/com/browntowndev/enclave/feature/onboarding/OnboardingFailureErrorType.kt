package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryOrLocalFailureErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

internal fun onboardingFailureErrorType(cause: Throwable): OperationErrorType =
    discoveryOrLocalFailureErrorType(cause)

/** A null cause maps to HTTP_5XX rather than UNKNOWN. */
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

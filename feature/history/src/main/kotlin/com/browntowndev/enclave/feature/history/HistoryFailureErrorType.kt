package com.browntowndev.enclave.feature.history

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryOrLocalFailureErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

internal fun historyFailureErrorType(cause: Throwable): OperationErrorType =
    discoveryOrLocalFailureErrorType(cause)

internal fun ViewModelErrorHandler.handleHistoryFailure(
    operationName: String,
    userMessage: String,
    cause: Throwable,
    devMessage: String,
) {
    handleExpected(
        operationName = operationName,
        userMessage = userMessage,
        cause = cause,
        errorType = historyFailureErrorType(cause),
        devMessage = devMessage,
    )
}

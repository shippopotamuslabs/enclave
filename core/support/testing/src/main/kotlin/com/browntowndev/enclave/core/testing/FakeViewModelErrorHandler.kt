package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** Recording [ViewModelErrorHandler] fake (ENC-28). */
class FakeViewModelErrorHandler : ViewModelErrorHandler {
    private val _errorEvents = Channel<String>(Channel.BUFFERED)
    override val errorEvents: Flow<String> = _errorEvents.receiveAsFlow()

    val handledRequests = mutableListOf<ViewModelErrorRequest>()
    val handledThrowables = mutableListOf<Throwable>()
    val handledMessages = mutableListOf<String>()
    val handledOperationNames = mutableListOf<String>()
    val handledUserMessages = mutableListOf<String>()
    val handledClassifications = mutableListOf<FailureClassification>()

    override fun handleError(request: ViewModelErrorRequest) {
        handledRequests += request
        handledClassifications += request.classification
        request.cause?.let { handledThrowables += it }
        handledMessages += request.devMessage ?: request.cause?.message ?: request.operationName
        handledOperationNames += request.operationName
        handledUserMessages += request.userMessage
        _errorEvents.trySend(request.userMessage)
    }

    override fun coroutineExceptionHandler(
        operationName: String,
        devMessage: String,
        userMessage: String,
        classification: FailureClassification,
        errorType: OperationErrorType?,
    ): CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            handleError(
                ViewModelErrorRequest(
                    operationName = operationName,
                    classification = classification,
                    userMessage = userMessage,
                    cause = throwable,
                    errorType = errorType,
                    devMessage = devMessage,
                ),
            )
        }
}

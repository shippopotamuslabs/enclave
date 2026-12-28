package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** Recording [ViewModelErrorHandler] fake (ENC-28). */
class FakeViewModelErrorHandler : ViewModelErrorHandler {
    private val _errorEvents = Channel<String>(Channel.BUFFERED)
    override val errorEvents: Flow<String> = _errorEvents.receiveAsFlow()

    val handledRequests = mutableListOf<ViewModelErrorRequest>()

    val handledThrowables: List<Throwable>
        get() = handledRequests.mapNotNull { it.cause }

    val handledMessages: List<String>
        get() = handledRequests.map { it.devMessage ?: it.cause?.message ?: it.operationName }

    val handledOperationNames: List<String>
        get() = handledRequests.map { it.operationName }

    val handledUserMessages: List<String>
        get() = handledRequests.map { it.userMessage }

    val handledClassifications: List<FailureClassification>
        get() = handledRequests.map { it.classification }

    override fun handleError(request: ViewModelErrorRequest) {
        // Mirror ViewModelErrorHandlerImpl: a cancelled cause is dropped
        // entirely (no record, no outcome, no UI event).
        if (request.cause is CancellationException) return
        handledRequests += request
        _errorEvents.trySend(request.userMessage)
    }
}

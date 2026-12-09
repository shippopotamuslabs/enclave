package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** Recording [ViewModelErrorHandler] fake (ENC-28). */
class FakeViewModelErrorHandler : ViewModelErrorHandler {
    private val _errorEvents = Channel<String>(Channel.BUFFERED)
    override val errorEvents: Flow<String> = _errorEvents.receiveAsFlow()

    val handledThrowables = mutableListOf<Throwable>()
    val handledMessages = mutableListOf<String>()
    val handledTags = mutableListOf<String>()
    val handledUserMessages = mutableListOf<String>()
    val handledClassifications = mutableListOf<FailureClassification>()

    override fun handleError(
        tag: String,
        message: String,
        throwable: Throwable,
        userMessage: String,
        classification: FailureClassification,
    ) {
        handledClassifications += classification
        handledThrowables += throwable
        handledMessages += message
        handledTags += tag
        handledUserMessages += userMessage
        _errorEvents.trySend(userMessage)
    }

    override fun coroutineExceptionHandler(
        tag: String,
        message: String,
        userMessage: String,
    ): CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            handledThrowables += throwable
            handledMessages += message
            _errorEvents.trySend(userMessage)
        }
}

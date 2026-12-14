package com.browntowndev.enclave.feature.download
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableSharedFlow

/** Recording [ViewModelErrorHandler] fake for the download test suites (ENC-28). */
class FakeViewModelErrorHandler : ViewModelErrorHandler {
    data class RecordedError(
        val operationName: String,
        val classification: FailureClassification,
        val devMessage: String?,
        val cause: Throwable?,
        val userMessage: String,
    )

    override val errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)

    val recordedErrors = mutableListOf<RecordedError>()

    override fun handleError(request: ViewModelErrorRequest) {
        recordedErrors +=
            RecordedError(
                operationName = request.operationName,
                classification = request.classification,
                devMessage = request.devMessage,
                cause = request.cause,
                userMessage = request.userMessage,
            )
        errorEvents.tryEmit(request.userMessage)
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

/** Recording [DownloadPlanRefresher] for the download test suites (ENC-28). */
class RecordingDownloadPlanRefresher : DownloadPlanRefresher {
    var refreshCount = 0
        private set

    override suspend fun refresh() {
        refreshCount++
    }
}

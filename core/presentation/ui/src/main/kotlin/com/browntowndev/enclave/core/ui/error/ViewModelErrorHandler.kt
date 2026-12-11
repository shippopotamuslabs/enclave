package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.Flow

/**
 * Interface for a centralized ViewModel error handler.
 */
interface ViewModelErrorHandler {
    /**
     * One-shot user-facing error messages to display in a Snackbar,
     * delivered via Channel semantics (ENC-233) so events emitted while
     * no collector is attached are buffered, not dropped.
     */
    val errorEvents: Flow<String>

    /**
     * Handles an error by logging it and optionally displaying a user-facing message.
     * @param tag The tag for the error (usually the class name).
     * @param message A developer-facing description of the error.
     * @param throwable The [Throwable] that was caught.
     * @param userMessage A user-friendly message to display in the UI.
     */
    fun handleError(
        tag: String,
        message: String,
        throwable: Throwable,
        userMessage: String = "An unexpected error occurred",
        classification: FailureClassification = FailureClassification.EXCEPTIONAL,
    )

    /**
     * Creates a [CoroutineExceptionHandler] that routes errors to [handleError].
     * @param tag The tag for the error.
     * @param message A developer-facing description.
     * @param userMessage A user-friendly message.
     */
    fun coroutineExceptionHandler(
        tag: String,
        message: String,
        userMessage: String = "An unexpected error occurred",
    ): CoroutineExceptionHandler
}

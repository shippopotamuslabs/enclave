package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.Flow

/**
 * One bounded failure report at the presentation boundary (ENC-841).
 *
 * [operationName] is a bounded dot-separated name (e.g.
 * `chat.history.delete`); it must never carry ids, paths or user input.
 * [classification] is the caller's judgement of the failure's nature:
 * expected failures are routine business outcomes, exceptional failures
 * indicate a bug or broken invariant. [userMessage] is caller copy shown
 * for expected failures; it is ignored for exceptional failures, where a
 * safe generic message is shown instead. [devMessage] is a developer
 * diagnostic, scrubbed downstream before persistence; it defaults to
 * [cause]'s message when omitted.
 */
data class ViewModelErrorRequest(
    val operationName: String,
    val classification: FailureClassification,
    val userMessage: String,
    val cause: Throwable? = null,
    val errorType: OperationErrorType? = null,
    val devMessage: String? = null,
) {
    companion object {
        /** Expected-failure shape: caller copy is shown to the user. */
        fun expected(
            operationName: String,
            userMessage: String,
            cause: Throwable? = null,
            errorType: OperationErrorType? = null,
            devMessage: String? = null,
        ): ViewModelErrorRequest =
            ViewModelErrorRequest(
                operationName = operationName,
                classification = FailureClassification.EXPECTED,
                userMessage = userMessage,
                cause = cause,
                errorType = errorType,
                devMessage = devMessage,
            )

        /** Exceptional-failure shape: no caller copy; the generic message is shown. */
        fun exceptional(
            operationName: String,
            cause: Throwable? = null,
            errorType: OperationErrorType? = null,
            devMessage: String? = null,
            userMessage: String = "",
        ): ViewModelErrorRequest =
            ViewModelErrorRequest(
                operationName = operationName,
                classification = FailureClassification.EXCEPTIONAL,
                userMessage = userMessage,
                cause = cause,
                errorType = errorType,
                devMessage = devMessage,
            )
    }
}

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
     * Records the failure exactly once at this boundary (local log and/or
     * crash sink by classification, plus an operation outcome) and shows
     * a user-facing message, debounced. A cancelled [ViewModelErrorRequest.cause]
     * is ignored entirely: no record, no outcome, no UI event.
     */
    fun handleError(request: ViewModelErrorRequest)

    /**
     * Reports an expected (routine business-outcome) failure. [devMessage]
     * defaults to [cause]'s message at the recording boundary, so callers
     * pass it only when it differs from the cause's message.
     */
    fun handleExpected(
        operationName: String,
        userMessage: String,
        cause: Throwable? = null,
        errorType: OperationErrorType? = null,
        devMessage: String? = null,
    ) {
        handleError(
            ViewModelErrorRequest.expected(
                operationName = operationName,
                userMessage = userMessage,
                cause = cause,
                errorType = errorType,
                devMessage = devMessage,
            ),
        )
    }

    /**
     * Reports an exceptional (bug / broken invariant) failure. The safe
     * generic message is shown to the user; [userMessage] is retained on
     * the request shape for callers that already carry copy, but ignored
     * at the boundary.
     */
    fun handleExceptional(
        operationName: String,
        cause: Throwable? = null,
        errorType: OperationErrorType? = null,
        devMessage: String? = null,
        userMessage: String = "",
    ) {
        handleError(
            ViewModelErrorRequest.exceptional(
                operationName = operationName,
                cause = cause,
                errorType = errorType,
                devMessage = devMessage,
                userMessage = userMessage,
            ),
        )
    }

    /**
     * Creates a [CoroutineExceptionHandler] that routes uncaught coroutine
     * failures to [handleError] as a report for [operationName] with the
     * given [classification] (exceptional by default: an uncaught failure
     * escaping a launched block is presumed unexpected unless the caller
     * declares the operation's failures expected).
     */
    fun coroutineExceptionHandler(
        operationName: String,
        devMessage: String,
        userMessage: String,
        classification: FailureClassification = FailureClassification.EXCEPTIONAL,
        errorType: OperationErrorType? = null,
        errorTypeForCause: ((Throwable) -> OperationErrorType)? = null,
    ): CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            handleError(
                ViewModelErrorRequest(
                    operationName = operationName,
                    classification = classification,
                    userMessage = userMessage,
                    cause = throwable,
                    errorType = errorTypeForCause?.invoke(throwable) ?: errorType,
                    devMessage = devMessage,
                ),
            )
        }
}

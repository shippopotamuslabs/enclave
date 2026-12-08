package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ViewModelErrorHandlerImpl
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val clock: Clock,
    ) : ViewModelErrorHandler {
        private val _errorEvents =
            MutableSharedFlow<String>(
                replay = 0,
                extraBufferCapacity = 1,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        override val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

        private var lastErrorTime = -5000L
        private val DEBOUNCE_MILLIS = 5000L

        override fun handleError(
            tag: String,
            message: String,
            throwable: Throwable,
            userMessage: String,
            classification: FailureClassification,
        ) {
            if (throwable is CancellationException) return

            // 1. Record exactly once at this boundary, in the failure's class:
            // exceptional failures go to the crash sink; expected failures
            // stay local operational signal (canon section 11, E2).
            when (classification) {
                FailureClassification.EXCEPTIONAL ->
                    loggingPort.recordExceptionalFailure(tag, message, throwable)
                FailureClassification.EXPECTED ->
                    loggingPort.warning(tag, message, throwable)
            }

            // 2. Debounce and emit user-facing message
            val currentTime = clock.currentTimeMillis()
            if (currentTime - lastErrorTime >= DEBOUNCE_MILLIS) {
                lastErrorTime = currentTime
                _errorEvents.tryEmit(userMessage)
            }
        }

        override fun coroutineExceptionHandler(
            tag: String,
            message: String,
            userMessage: String,
        ): CoroutineExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                handleError(tag, message, throwable, userMessage)
            }
    }

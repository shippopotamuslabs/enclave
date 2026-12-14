package com.browntowndev.enclave.core.ui.error
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.util.Log
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlin.coroutines.CoroutineContext

/**
 * Global exception handler that catches uncaught coroutine exceptions.
 * Registered via ServiceLoader in app/src/main/resources/META-INF/services/kotlinx.coroutines.CoroutineExceptionHandler
 */

/**
 * Plain-callback sink for exceptional failures (ENC-231 inversion):
 * :core:presentation:ui no longer depends on a logging port; the app shell binds
 * this to its logging implementation.
 */
fun interface ExceptionalFailureRecorder {
    fun record(
        tag: String,
        message: String,
        throwable: Throwable,
    )
}

class GlobalErrorHandler : CoroutineExceptionHandler {
    override val key = CoroutineExceptionHandler.Key

    companion object {
        /**
         * Attachable sink for uncaught coroutine failures (ENC-275).
         *
         * Coroutine infrastructure instantiates this handler itself through
         * ServiceLoader, so the instance that fires is not reachable from DI.
         * The sink therefore lives here, shared by every instance: attaching
         * once at app startup routes failures from whichever instance the
         * ServiceLoader created to the singleton [ViewModelErrorHandler],
         * which records the failure exactly once (crash sink + outcome) and
         * shows the generic message with its Ref code.
         */
        @Volatile
        private var attachedErrorHandler: ViewModelErrorHandler? = null

        fun attach(errorHandler: ViewModelErrorHandler) {
            attachedErrorHandler = errorHandler
        }

        internal fun detach() {
            attachedErrorHandler = null
        }
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ErrorHandlerEntryPoint {
        fun exceptionalFailureRecorder(): ExceptionalFailureRecorder
    }

    override fun handleException(
        context: CoroutineContext,
        exception: Throwable,
    ) {
        // Cancellation is not a failure (canon section 11): record nothing.
        if (exception is CancellationException) return

        // Attached sink (ENC-275): the shell handler records the failure
        // exactly once and shows generic copy with its Ref code. Return here
        // so the recorder fallback below never records a second time.
        attachedErrorHandler?.let { errorHandler ->
            try {
                errorHandler.handleError(
                    ViewModelErrorRequest(
                        operationName = "app.uncaught",
                        classification = FailureClassification.EXCEPTIONAL,
                        userMessage = "",
                        cause = exception,
                    ),
                )
            } catch (e: Exception) {
                logFallback("Failed to route global exception to error handler", e)
            }
            return
        }

        val app = ErrorHandlerContextProvider.application
        if (app == null) {
            // Hilt/application not ready yet: last-resort scrubbed logcat record
            // instead of silently dropping the exceptional failure.
            logFallback("Uncaught coroutine exception", exception)
            return
        }

        try {
            val entryPoint =
                EntryPointAccessors.fromApplication(
                    app,
                    ErrorHandlerEntryPoint::class.java,
                )
            val recorder = entryPoint.exceptionalFailureRecorder()

            // Reaching this handler means unhandled: exceptional by canon E2.
            recorder.record("GlobalErrorHandler", "Uncaught coroutine exception", exception)
        } catch (e: Exception) {
            // Fallback if Hilt is not yet initialized or other issues.
            // Scrubbed: raw throwables must never reach logcat unsanitised (F6).
            logFallback("Failed to log global exception", e)
            logFallback("Original exception", exception)
        }
    }

    private fun logFallback(
        message: String,
        throwable: Throwable,
    ) {
        Log.e(
            "GlobalErrorHandler",
            TelemetryPiiScrubber.scrub(message).orEmpty(),
            TelemetryPiiScrubber.sanitizeThrowable(throwable),
        )
    }
}

/**
 * A [ContentProvider] used to capture the application [Context] at process start.
 * This is the Android-recommended way to provide context to static/ServiceLoader-instantiated
 * classes without relying on public mutating globals.
 */
class ErrorHandlerContextProvider : ContentProvider() {
    companion object {
        var application: Application? = null
            private set
    }

    override fun onCreate(): Boolean {
        application = context?.applicationContext as? Application
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}

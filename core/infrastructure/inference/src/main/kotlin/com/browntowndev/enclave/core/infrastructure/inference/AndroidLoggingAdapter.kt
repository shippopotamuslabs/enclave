package com.browntowndev.enclave.core.infrastructure.inference

import android.util.Log
import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local-only implementation of [LocalLoggingPort] that uses Android's
 * Log utility. Debug and info logs are gated on [BuildConfig.DEBUG],
 * and warning/error messages plus exception chains are scrubbed before
 * reaching logcat. Exceptional-failure egress (gate, scrub,
 * Crashlytics) is owned by the telemetry router behind
 * `ExceptionalFailurePort` (ENC-281); the app-shell composite adapter
 * pairs this local log with that egress, which keeps the DI graph
 * acyclic (no Provider-masked cycle).
 */
@Singleton
class AndroidLoggingAdapter
    @VisibleForTesting
    internal constructor(
        private val isDebug: Boolean,
    ) : LocalLoggingPort {
        @Inject
        constructor() : this(
            isDebug = BuildConfig.DEBUG,
        )

        override fun debug(
            tag: String,
            message: String,
        ) {
            if (!isDebug) return
            Log.d(tag, message)
        }

        override fun info(
            tag: String,
            message: String,
        ) {
            if (!isDebug) return
            Log.i(tag, message)
        }

        override fun warning(
            tag: String,
            message: String,
        ) {
            Log.w(tag, TelemetryPiiScrubber.scrub(message).orEmpty())
        }

        override fun warning(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            Log.w(
                tag,
                TelemetryPiiScrubber.scrub(message).orEmpty(),
                TelemetryPiiScrubber.sanitizeThrowable(throwable),
            )
        }

        // ENC-271: error() is local operational logging only. It never
        // reaches the crash sink, so expected failures/handled errors
        // cannot pollute it. Exceptional failures go through the
        // composite adapter's recordExceptionalFailure (ENC-281).
        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            logLocally(tag, message, throwable)
        }

        private fun logLocally(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            val scrubbedMessage = TelemetryPiiScrubber.scrub(message).orEmpty()
            val sanitizedThrowable = throwable?.let(TelemetryPiiScrubber::sanitizeThrowable)
            Log.e(tag, scrubbedMessage, sanitizedThrowable)
        }
    }

package com.browntowndev.enclave.core.infrastructure.inference

import android.util.Log
import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of [LoggingPort] that uses Android's Log utility.
 * Debug and info logs are gated on [BuildConfig.DEBUG], and warning/error messages plus
 * exception chains are scrubbed before reaching logcat. Exceptional-failure
 * egress (gate, scrub, Crashlytics) is owned by the telemetry router
 * behind [ExceptionalFailurePort] (ENC-281); this adapter only logs
 * locally and delegates.
 */
@Singleton
class AndroidLoggingAdapter
    @VisibleForTesting
    internal constructor(
        private val exceptionalFailurePort: ExceptionalFailurePort,
        private val isDebug: Boolean,
    ) : LoggingPort {
        @Inject
        constructor(
            exceptionalFailurePort: ExceptionalFailurePort,
        ) : this(
            exceptionalFailurePort = exceptionalFailurePort,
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
        // cannot pollute it. Exceptional failures go through
        // recordExceptionalFailure.
        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            logLocally(tag, message, throwable)
        }

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            logLocally(tag, message, throwable)
            // The router re-applies the consent gate and scrubbing for
            // egress; this adapter owns local Logcat behavior only.
            exceptionalFailurePort.recordExceptionalFailure(tag, message, throwable)
        }

        // Single scrub-and-log path for both entry points so PII handling
        // cannot diverge between local error logging and exceptional
        // recording.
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

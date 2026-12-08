package com.browntowndev.enclave.feature.inference

import android.util.Log
import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.crashlytics.FirebaseCrashlytics
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of [LoggingPort] that uses Android's Log utility.
 * Debug and info logs are gated on [BuildConfig.DEBUG], and warning/error messages plus
 * exception chains are scrubbed before reaching logcat or Crashlytics.
 */
@Singleton
class AndroidLoggingAdapter
    @VisibleForTesting
    internal constructor(
        private val errorTrackingGate: AutomaticErrorTrackingGate,
        private val isDebug: Boolean,
    ) : LoggingPort {
        @Inject
        constructor(
            errorTrackingGate: AutomaticErrorTrackingGate,
        ) : this(errorTrackingGate = errorTrackingGate, isDebug = BuildConfig.DEBUG)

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

        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            val scrubbedMessage = TelemetryPiiScrubber.scrub(message).orEmpty()
            val sanitizedThrowable = throwable?.let(TelemetryPiiScrubber::sanitizeThrowable)
            Log.e(tag, scrubbedMessage, sanitizedThrowable)
            if (sanitizedThrowable == null || !errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            recordExceptionToCrashlytics(tag, scrubbedMessage, sanitizedThrowable)
        }

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            val scrubbedMessage = TelemetryPiiScrubber.scrub(message).orEmpty()
            val sanitizedThrowable = TelemetryPiiScrubber.sanitizeThrowable(throwable)
            Log.e(tag, scrubbedMessage, sanitizedThrowable)
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            recordExceptionToCrashlytics(tag, scrubbedMessage, sanitizedThrowable)
        }

        private fun recordExceptionToCrashlytics(
            tag: String,
            scrubbedMessage: String,
            sanitizedThrowable: Throwable,
        ) {
            runCatching {
                val crashlytics = FirebaseCrashlytics.getInstance()
                crashlytics.log("$tag: $scrubbedMessage")
                crashlytics.recordException(sanitizedThrowable)
            }.onFailure {
                Log.e("AndroidLoggingAdapter", "Crashlytics not available. Error: $scrubbedMessage", sanitizedThrowable)
            }
        }
    }

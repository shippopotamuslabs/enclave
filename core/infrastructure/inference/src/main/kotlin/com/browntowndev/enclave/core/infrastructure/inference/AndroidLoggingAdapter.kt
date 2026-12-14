package com.browntowndev.enclave.core.infrastructure.inference

import android.util.Log
import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProvider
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
        private val correlationProvider: TelemetryCorrelationProvider,
        private val isDebug: Boolean,
    ) : LoggingPort {
        @Inject
        constructor(
            errorTrackingGate: AutomaticErrorTrackingGate,
            correlationProvider: TelemetryCorrelationProvider,
        ) : this(
            errorTrackingGate = errorTrackingGate,
            correlationProvider = correlationProvider,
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

        // ENC-271: error() is local operational logging only. It never touches
        // Crashlytics, so expected failures/handled errors cannot pollute the
        // crash sink. Exceptional failures go through recordExceptionalFailure.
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
            val (scrubbedMessage, sanitizedThrowable) = logLocally(tag, message, throwable)
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            // Non-null: recordExceptionalFailure always carries a throwable.
            publishToCrashlytics(tag, scrubbedMessage, checkNotNull(sanitizedThrowable))
        }

        // Single scrub-and-log path for both entry points so PII handling
        // cannot diverge between local error logging and exceptional recording.
        private fun logLocally(
            tag: String,
            message: String,
            throwable: Throwable?,
        ): Pair<String, Throwable?> {
            val scrubbedMessage = TelemetryPiiScrubber.scrub(message).orEmpty()
            val sanitizedThrowable = throwable?.let(TelemetryPiiScrubber::sanitizeThrowable)
            Log.e(tag, scrubbedMessage, sanitizedThrowable)
            return scrubbedMessage to sanitizedThrowable
        }

        private fun publishToCrashlytics(
            tag: String,
            scrubbedMessage: String,
            sanitizedThrowable: Throwable,
        ) {
            runCatching {
                val crashlytics = FirebaseCrashlytics.getInstance()
                // ENC-840: mirror the OTel correlation attributes as Crashlytics
                // custom keys so the two stores pivot into each other. Optional
                // metadata must not gate the crash report: a mirroring failure
                // degrades to missing custom keys, never a lost crash.
                runCatching {
                    val correlation = correlationProvider.correlationContext()
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.SESSION_ID, correlation.sessionId)
                    crashlytics.setCustomKey(
                        TelemetryCorrelationAttributes.INSTALL_ID_HASH,
                        correlation.installIdHash,
                    )
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.APP_VERSION, correlation.appVersion)
                }
                crashlytics.log("$tag: $scrubbedMessage")
                crashlytics.recordException(sanitizedThrowable)
            }.onFailure {
                Log.e("AndroidLoggingAdapter", "Crashlytics not available. Error: $scrubbedMessage", sanitizedThrowable)
            }
        }
    }

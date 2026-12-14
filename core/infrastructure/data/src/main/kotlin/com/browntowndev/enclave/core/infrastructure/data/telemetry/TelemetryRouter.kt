package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProvider
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.crashlytics.FirebaseCrashlytics
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Telemetry router inbound for exceptional failures (ENC-281): the only
 * Crashlytics SDK touchpoint besides OTel bootstrap. Owns the consent
 * gate, scrubbing, correlation custom keys and recording for the
 * exceptional class; the record itself lives in Crashlytics only (no
 * OTLP dual delivery, no bare counter — callers' operation-outcome
 * emission owns `enclave.operation.outcomes{enclave.failure.class=...}`).
 *
 * Behavior moved unchanged from the former `AndroidLoggingAdapter`
 * Crashlytics leg (ENC-672/ENC-840): gate first, then custom keys,
 * breadcrumb log, then recording, in that order; SDK failure degrades
 * to a local warning and never throws. The logging dependency is a
 * [Provider] because the internal logging adapter delegates back here
 * (construction cycle); it is only ever asked to warn locally.
 */
@Singleton
class TelemetryRouter
    @Inject
    constructor(
        private val errorTrackingGate: AutomaticErrorTrackingGate,
        private val correlationProvider: TelemetryCorrelationProvider,
        @InternalTelemetryLogging private val loggingPortProvider: Provider<LoggingPort>,
    ) : ExceptionalFailurePort {
        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            val scrubbedMessage = TelemetryPiiScrubber.scrub(message).orEmpty()
            val sanitizedThrowable = TelemetryPiiScrubber.sanitizeThrowable(throwable)
            runCatching {
                val crashlytics = FirebaseCrashlytics.getInstance()
                // ENC-840: mirror the OTel correlation attributes as Crashlytics
                // custom keys so the two stores pivot into each other.
                val correlation = correlationProvider.correlationContext()
                crashlytics.setCustomKey("session.id", correlation.sessionId)
                crashlytics.setCustomKey("enclave.install.id_hash", correlation.installIdHash)
                crashlytics.setCustomKey("app.version", correlation.appVersion)
                crashlytics.log("$tag: $scrubbedMessage")
                crashlytics.recordException(sanitizedThrowable)
            }.onFailure {
                loggingPortProvider.get().warning(
                    TAG,
                    "Crashlytics not available. Error: $scrubbedMessage",
                    sanitizedThrowable,
                )
            }
        }

        override fun setExceptionalTrackingEnabled(enabled: Boolean) {
            runCatching {
                FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(enabled)
            }.onFailure { error ->
                loggingPortProvider.get().warning(
                    TAG,
                    "Failed to set Crashlytics collection enabled=$enabled: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                )
            }
        }

        companion object {
            private const val TAG = "TelemetryRouter"
        }
    }

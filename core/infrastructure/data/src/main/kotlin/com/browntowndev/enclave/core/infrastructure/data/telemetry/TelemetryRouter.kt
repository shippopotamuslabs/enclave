package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProvider
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.crashlytics.FirebaseCrashlytics
import javax.inject.Inject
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
 * to a local warning and never throws. The local dependency is the
 * narrow [LocalLoggingPort] directly: the Android Log adapter
 * implements only that surface, so the graph stays acyclic with no
 * Provider-masked cycle (ENC-281). Correlation mirroring is optional
 * metadata and never gates the crash record itself (ENC-840).
 */
@Singleton
class TelemetryRouter
    @Inject
    constructor(
        private val errorTrackingGate: AutomaticErrorTrackingGate,
        private val correlationProvider: TelemetryCorrelationProvider,
        @InternalTelemetryLogging private val localLoggingPort: LocalLoggingPort,
    ) : ExceptionalFailurePort {
        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            recordExceptionalFailure(tag, message, throwable, correlationId = null)
        }

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
            correlationId: String?,
        ) {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            val scrubbedMessage = TelemetryPiiScrubber.scrub(message).orEmpty()
            val sanitizedThrowable = TelemetryPiiScrubber.sanitizeThrowable(throwable)
            runCatching {
                val crashlytics = FirebaseCrashlytics.getInstance()
                // ENC-840: mirror the OTel correlation attributes as Crashlytics
                // custom keys so the two stores pivot into each other. A
                // mirroring failure degrades to missing custom keys only.
                runCatching {
                    val correlation = correlationProvider.correlationContext()
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.SESSION_ID, correlation.sessionId)
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.INSTALL_ID_HASH, correlation.installIdHash)
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.APP_VERSION, correlation.appVersion)
                    correlationId?.takeIf { it.isNotBlank() }?.let { ref ->
                        crashlytics.setCustomKey(
                            TelemetryCorrelationAttributes.CORRELATION_ID,
                            TelemetryPiiScrubber.scrub(ref).orEmpty(),
                        )
                    }
                }
                crashlytics.log("$tag: $scrubbedMessage")
                crashlytics.recordException(sanitizedThrowable)
            }.onFailure {
                localLoggingPort.warning(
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
                localLoggingPort.warning(
                    TAG,
                    "Failed to set Crashlytics collection enabled=$enabled: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                )
            }
        }

        companion object {
            private const val TAG = "TelemetryRouter"
        }
    }

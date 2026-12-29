package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.crashlytics.FirebaseCrashlytics
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Telemetry router inbound for exceptional failures (ENC-281): legacy
 * Crashlytics SDK touchpoint retained alongside OTel bootstrap during the
 * ENC-1286 Slice 2→Slice 4 transition. `CrashBoundaryImpl` in `:app` now
 * supersedes it for unexpected failure recording and consent toggling; this
 * router is scheduled for removal in ENC-1289. Owns the consent
 * gate, scrubbing, correlation custom keys and recording for the
 * exceptional class; the record itself lives in Crashlytics only (no
 * OTLP dual delivery, no bare counter — callers' operation-outcome
 * emission owns `enclave.operation.outcomes{enclave.failure.class=...}`).
 * Calling [setExceptionalTrackingEnabled] with `false` disables Crashlytics
 * collection and deletes unsent Crashlytics reports (ENC-1292).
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
        private val errorTrackingGate: AutomaticErrorTrackingGatePort,
        private val correlationProvider: TelemetryCorrelationProviderPort,
        @InternalTelemetryLogging private val localLoggingPort: LocalLoggingPort,
    ) : ExceptionalFailurePort {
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
                    // Crashlytics custom keys persist globally until overwritten; clear
                    // with "" when absent so a later failure never inherits a stale Ref.
                    val refValue =
                        correlationId
                            ?.takeIf { it.isNotBlank() }
                            ?.let { TelemetryPiiScrubber.scrub(it).orEmpty() }
                            .orEmpty()
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.CORRELATION_ID, refValue)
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
            val crashlytics =
                runCatching { FirebaseCrashlytics.getInstance() }.getOrElse { error ->
                    localLoggingPort.warning(
                        TAG,
                        "Failed to set Crashlytics collection enabled=$enabled: " +
                            TelemetryPiiScrubber.scrub(error.message).orEmpty(),
                    )
                    return
                }
            runCatching {
                crashlytics.setCrashlyticsCollectionEnabled(enabled)
            }.onFailure { error ->
                localLoggingPort.warning(
                    TAG,
                    "Failed to set Crashlytics collection enabled=$enabled: " +
                        TelemetryPiiScrubber.scrub(error.message).orEmpty(),
                )
            }
            if (!enabled) {
                runCatching {
                    crashlytics.deleteUnsentReports()
                }.onFailure { error ->
                    localLoggingPort.warning(
                        TAG,
                        "Failed to delete unsent Crashlytics reports: " +
                            TelemetryPiiScrubber.scrub(error.message).orEmpty(),
                    )
                }
            }
        }

        companion object {
            private const val TAG = "TelemetryRouter"
        }
    }

package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.CrashCollectionConsentPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.core.crashboundary.CrashBoundary
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.crashlytics.FirebaseCrashlytics
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-shell Crashlytics implementation of [CrashBoundary] and
 * [CrashCollectionConsentPort] (ENC-1286).
 *
 * Lives in `:app` so `:core:infrastructure:data` never references
 * `CrashBoundary` (enforced by `TelemetryConsolidationKonsistTest`). Owns the
 * consent gate, throwable sanitization, correlation custom-key mirroring,
 * bounded breadcrumb logging, and opt-out unsent report deletion.
 */
@Singleton
class CrashBoundaryImpl
    @Inject
    constructor(
        private val errorTrackingGate: AutomaticErrorTrackingGatePort,
        private val correlationProvider: TelemetryCorrelationProviderPort,
        @param:InternalTelemetryLogging private val localLoggingPort: LocalLoggingPort,
    ) : CrashBoundary,
        CrashCollectionConsentPort {
        override fun recordUnexpected(failure: UnexpectedFailure) {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            val sanitizedThrowable = TelemetryPiiScrubber.sanitizeThrowable(failure.throwable)
            val breadcrumb =
                TelemetryPiiScrubber
                    .scrub("${failure.site.code}:${failure.operation.value}:${failure.reason.code}")
                    .orEmpty()
            runCatching {
                val crashlytics = FirebaseCrashlytics.getInstance()
                // ENC-840: mirror OTel correlation attributes as Crashlytics custom
                // keys so both stores pivot into each other. A mirroring failure
                // degrades to missing custom keys only and never blocks recording.
                runCatching {
                    val correlation = correlationProvider.correlationContext()
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.SESSION_ID, correlation.sessionId)
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.INSTALL_ID_HASH, correlation.installIdHash)
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.APP_VERSION, correlation.appVersion)
                    // Crashlytics custom keys persist globally until overwritten; clear
                    // with "" when absent so a later failure never inherits a stale Ref.
                    val refValue =
                        failure.correlationId
                            ?.value
                            ?.takeIf { it.isNotBlank() }
                            ?.let { TelemetryPiiScrubber.scrub(it).orEmpty() }
                            .orEmpty()
                    crashlytics.setCustomKey(TelemetryCorrelationAttributes.CORRELATION_ID, refValue)
                }
                crashlytics.log(breadcrumb)
                crashlytics.recordException(sanitizedThrowable)
            }.onFailure {
                localLoggingPort.warning(
                    TAG,
                    "Crashlytics not available. Error: $breadcrumb",
                    sanitizedThrowable,
                )
            }
        }

        override fun setCrashCollectionEnabled(enabled: Boolean) {
            runCatching {
                FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(enabled)
            }.onFailure { error ->
                localLoggingPort.warning(
                    TAG,
                    "Failed to set Crashlytics collection enabled=$enabled: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                )
            }
            if (!enabled) {
                runCatching {
                    FirebaseCrashlytics.getInstance().deleteUnsentReports()
                }.onFailure { error ->
                    localLoggingPort.warning(
                        TAG,
                        "Failed to delete unsent Crashlytics reports: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                    )
                }
            }
        }

        companion object {
            private const val TAG = "CrashBoundaryImpl"
        }
    }

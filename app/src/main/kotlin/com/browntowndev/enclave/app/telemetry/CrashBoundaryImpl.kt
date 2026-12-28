package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.CrashCollectionConsentPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.core.crashboundary.CrashBoundary
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.crashlytics.FirebaseCrashlytics
import kotlinx.coroutines.CancellationException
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
        // Serializes global Crashlytics custom-key mutations, recording, and
        // consent toggles/report deletion so concurrent calls cannot leak stale
        // keys across exceptions or race past an opt-out.
        private val crashlyticsLock = Any()

        override fun recordUnexpected(failure: UnexpectedFailure) {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            val sanitizedThrowable = TelemetryPiiScrubber.sanitizeThrowable(failure.throwable)
            val breadcrumb =
                TelemetryPiiScrubber
                    .scrub("${failure.site.code}:${failure.operation.value}:${failure.reason.code}")
                    .orEmpty()
            synchronized(crashlyticsLock) {
                if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                    return
                }
                runCrashlytics(
                    onFailure = { error ->
                        localLoggingPort.warning(
                            TAG,
                            "Crashlytics not available. Error: $breadcrumb " +
                                "(${TelemetryPiiScrubber.scrub(error.message).orEmpty()})",
                            sanitizedThrowable,
                        )
                    },
                ) {
                    val crashlytics = FirebaseCrashlytics.getInstance()
                    mirrorCorrelationKeys(crashlytics, failure.correlationId)
                    crashlytics.log(breadcrumb)
                    crashlytics.recordException(sanitizedThrowable)
                }
            }
        }

        override fun setCrashCollectionEnabled(enabled: Boolean) {
            synchronized(crashlyticsLock) {
                runCrashlytics(
                    onFailure = { error ->
                        localLoggingPort.warning(
                            TAG,
                            "Failed to set Crashlytics collection enabled=$enabled: " +
                                TelemetryPiiScrubber.scrub(error.message).orEmpty(),
                        )
                    },
                ) {
                    FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(enabled)
                }
                if (!enabled) {
                    runCrashlytics(
                        onFailure = { error ->
                            localLoggingPort.warning(
                                TAG,
                                "Failed to delete unsent Crashlytics reports: " +
                                    TelemetryPiiScrubber.scrub(error.message).orEmpty(),
                            )
                        },
                    ) {
                        FirebaseCrashlytics.getInstance().deleteUnsentReports()
                    }
                }
            }
        }

        private fun mirrorCorrelationKeys(
            crashlytics: FirebaseCrashlytics,
            correlationId: CorrelationId?,
        ) {
            // ENC-840: mirror OTel correlation attributes as Crashlytics custom
            // keys so both stores pivot into each other. A mirroring failure
            // degrades to missing keys only and never blocks crash recording.
            runCrashlytics(
                onFailure = { error ->
                    localLoggingPort.warning(
                        TAG,
                        "Failed to mirror correlation context: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                    )
                },
            ) {
                val correlation = correlationProvider.correlationContext()
                crashlytics.setCustomKey(TelemetryCorrelationAttributes.SESSION_ID, correlation.sessionId)
                crashlytics.setCustomKey(TelemetryCorrelationAttributes.INSTALL_ID_HASH, correlation.installIdHash)
                crashlytics.setCustomKey(TelemetryCorrelationAttributes.APP_VERSION, correlation.appVersion)
            }
            // Crashlytics custom keys persist globally until overwritten; update
            // or clear with "" independently of correlationProvider so a provider
            // failure never leaves a stale Ref attached to a later failure.
            runCrashlytics(
                onFailure = { error ->
                    localLoggingPort.warning(
                        TAG,
                        "Failed to mirror correlation id: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                    )
                },
            ) {
                val refValue =
                    correlationId
                        ?.value
                        ?.takeIf { it.isNotBlank() }
                        ?.let { TelemetryPiiScrubber.scrub(it).orEmpty() }
                        .orEmpty()
                crashlytics.setCustomKey(TelemetryCorrelationAttributes.CORRELATION_ID, refValue)
            }
        }

        private inline fun runCrashlytics(
            onFailure: (Throwable) -> Unit,
            block: () -> Unit,
        ) {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                onFailure(error)
            } catch (error: LinkageError) {
                onFailure(error)
            }
        }

        companion object {
            private const val TAG = "CrashBoundaryImpl"
        }
    }

package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryAppVersion
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TelemetryInstallIdHash
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySessionId
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Concrete Room-backed implementation of the unified [Telemetry] facade (ENC-1286).
 *
 * Enforces the automatic-error-tracking consent gate, stamps persist-time
 * correlation context on [OperationOutcome] records (ENC-840), caps the outbox
 * at [MAX_ROWS] via [EVICTION_BATCH] eviction, and triggers immediate upload
 * scheduling when available.
 */
@Singleton
class TelemetryImpl
    @Inject
    constructor(
        private val dao: TelemetryEventDao,
        @param:InternalTelemetryLogging private val loggingPort: LocalLoggingPort,
        private val errorTrackingGate: AutomaticErrorTrackingGatePort,
        private val correlationProvider: TelemetryCorrelationProviderPort,
        private val telemetryUploadScheduler: TelemetryUploadSchedulerPort? = null,
    ) : Telemetry {
        override suspend fun emit(event: TelemetryEvent) {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            val entity =
                when (event) {
                    is InferenceOutcome -> event.toEntity()
                    is ToolOutcome -> event.toEntity()
                    is OperationOutcome -> stampOperationOutcome(event).toEntity()
                    is ProviderMetric -> event.toEntity()
                }
            persist(entity)
        }

        /**
         * Phase-2 pass-through: span emission lands with OTel tracing in ENC-1294.
         */
        override suspend fun <T> trace(
            span: TraceSpan,
            block: suspend () -> T,
        ): T = block()

        private suspend fun stampOperationOutcome(outcome: OperationOutcome): OperationOutcome {
            // ENC-840: capture correlation at persist time so a batch uploaded
            // in a later launch keeps the originating session/install values;
            // the emitter falls back to the live context for legacy rows.
            val correlation = suspendRunCatching { correlationProvider.correlationContext() }.getOrNull()
            return if (correlation != null) {
                outcome.copy(
                    sessionId = TelemetrySessionId(correlation.sessionId),
                    installIdHash = TelemetryInstallIdHash(correlation.installIdHash),
                    appVersion = TelemetryAppVersion(correlation.appVersion),
                )
            } else {
                outcome
            }
        }

        private suspend fun persist(entity: TelemetryEventEntity) {
            suspendRunCatching {
                dao.insert(entity)
                val count = dao.getCount()
                if (count > MAX_ROWS) {
                    dao.evictOldest(EVICTION_BATCH)
                }
                telemetryUploadScheduler?.triggerImmediateUpload()
            }.onFailure { error ->
                loggingPort.warning(
                    TAG,
                    "Failed to persist telemetry event: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                )
            }
        }

        companion object {
            private const val TAG = "TelemetryImpl"
            internal const val MAX_ROWS = 50_000
            internal const val EVICTION_BATCH = 1_000
        }
    }

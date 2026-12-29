package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.OperationOutcomePass
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryAppVersion
import com.browntowndev.enclave.domain.model.telemetry.TelemetryInstallIdHash
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySessionId
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TelemetryEventRepositoryImpl
    @Inject
    constructor(
        private val dao: TelemetryEventDao,
        @InternalTelemetryLogging private val loggingPort: LocalLoggingPort,
        private val errorTrackingGate: AutomaticErrorTrackingGatePort,
        private val correlationProvider: TelemetryCorrelationProviderPort,
        private val telemetryUploadScheduler: TelemetryUploadSchedulerPort? = null,
    ) : TelemetryEventPort {
        companion object {
            private const val TAG = "TelemetryEventRepository"
            private const val MAX_ROWS = 50_000
            private const val EVICTION_BATCH = 1_000
        }

        override suspend fun emitInferenceOutcome(outcome: InferenceOutcome) {
            persist(outcome.toEntity())
        }

        override suspend fun emitToolOutcome(outcome: ToolOutcome) {
            persist(outcome.toEntity())
        }

        override suspend fun emitOperationOutcome(
            outcome: OperationOutcome,
            pass: OperationOutcomePass,
        ) {
            // ENC-840: capture correlation at persist time so a batch uploaded
            // in a later launch keeps the originating session/install values;
            // the emitter falls back to the live context for legacy rows.
            val correlation = suspendRunCatching { correlationProvider.correlationContext() }.getOrNull()
            val stamped =
                if (correlation != null) {
                    outcome.copy(
                        sessionId = TelemetrySessionId(correlation.sessionId),
                        installIdHash = TelemetryInstallIdHash(correlation.installIdHash),
                        appVersion = TelemetryAppVersion(correlation.appVersion),
                    )
                } else {
                    outcome
                }
            persist(stamped.toEntity())
        }

        override suspend fun emitProviderMetric(metric: ProviderMetric) {
            persist(metric.toEntity())
        }

        private suspend fun persist(entity: TelemetryEventEntity) {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            suspendRunCatching {
                dao.insert(entity)
                val count = dao.getCount()
                if (count > MAX_ROWS) {
                    dao.evictOldest(EVICTION_BATCH)
                }
                telemetryUploadScheduler?.triggerImmediateUpload()
            }.onFailure { error ->
                loggingPort.warning(TAG, "Failed to persist telemetry event: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}")
            }
        }
    }

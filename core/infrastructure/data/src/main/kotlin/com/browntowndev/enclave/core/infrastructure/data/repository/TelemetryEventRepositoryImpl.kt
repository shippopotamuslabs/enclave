package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.infrastructure.data.sync.TelemetryUploadScheduler
import com.browntowndev.enclave.domain.model.telemetry.ExceptionRecord
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProvider
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TelemetryEventRepositoryImpl
    @Inject
    constructor(
        private val dao: TelemetryEventDao,
        @InternalTelemetryLogging private val loggingPort: LoggingPort,
        private val errorTrackingGate: AutomaticErrorTrackingGate,
        private val telemetryUploadScheduler: TelemetryUploadScheduler? = null,
        private val correlationProvider: TelemetryCorrelationProvider? = null,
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

        override suspend fun emitOperationOutcome(outcome: OperationOutcome) {
            // ENC-840: capture the producing launch's correlation at persist
            // time (without overwriting values a caller already set) so the
            // emitter stamps them verbatim on a later upload instead of the
            // uploading launch's live context.
            val correlation = correlationProvider?.correlationContext()
            val stamped =
                outcome.copy(
                    sessionId = outcome.sessionId ?: correlation?.sessionId,
                    installIdHash = outcome.installIdHash ?: correlation?.installIdHash,
                )
            persist(stamped.toEntity())
        }

        override suspend fun emitException(record: ExceptionRecord) {
            persist(record.toEntity())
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

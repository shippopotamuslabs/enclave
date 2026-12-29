package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadPort
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [TelemetryUploadPort] adapter (ENC-262): owns pending-batch upload
 * and acknowledgement against Room storage + the OTLP transport.
 *
 * Stale outbox policy (ENC-1291): records strictly older than
 * `nowMs - STALE_RECORD_MAX_AGE_MS` (Grafana Cloud Loki's 7-day
 * `reject_old_samples_max_age` default) are dropped with a bounded-enum
 * counter and purged locally instead of being re-stamped.
 */
@Singleton
class TelemetryUploadAdapter
    @Inject
    constructor(
        private val telemetryEventDao: TelemetryEventDao,
        private val otlpClient: TelemetryOtlpClient,
        private val loggingPort: LoggingPort,
        private val clock: Clock,
    ) : TelemetryUploadPort {
        override suspend fun uploadPending(): Result<Unit> {
            val cutoffMs = clock.currentTimeMillis() - STALE_RECORD_MAX_AGE_MS
            var lastProcessedIds: Set<String>? = null
            while (true) {
                val batch = telemetryEventDao.getPendingUploads(BATCH_SIZE)
                if (batch.isEmpty()) {
                    return Result.success(Unit)
                }
                val batchIds = batch.map { it.id }.toSet()
                if (batchIds == lastProcessedIds) {
                    return Result.success(Unit)
                }
                val (stale, fresh) = batch.partition { it.timestampMs < cutoffMs }
                val uploadResult =
                    if (fresh.isNotEmpty()) {
                        uploadFreshRecords(fresh)
                    } else {
                        Result.success(Unit)
                    }
                if (stale.isNotEmpty()) {
                    // Fresh upload already refreshed the token on mixed batches.
                    dropStaleRecords(stale, refreshToken = fresh.isEmpty())
                }
                if (uploadResult.isFailure) {
                    return uploadResult
                }
                lastProcessedIds = batchIds
            }
        }

        private suspend fun dropStaleRecords(
            stale: List<TelemetryEventEntity>,
            refreshToken: Boolean,
        ) {
            val counterResult =
                otlpClient.recordOutboxDropped(
                    count = stale.size,
                    reason = OutboxDropReason.STALE_PAST_LOKI_HORIZON,
                    refreshToken = refreshToken,
                )
            if (counterResult.isFailure) {
                loggingPort.warning(
                    TAG,
                    "Failed to record stale drop counter: ${
                        TelemetryPiiScrubber.scrub(counterResult.exceptionOrNull()?.message).orEmpty()
                    }",
                )
            }
            loggingPort.warning(
                TAG,
                "Dropping ${stale.size} stale telemetry event(s) (reason=${OutboxDropReason.STALE_PAST_LOKI_HORIZON.code})",
            )
            telemetryEventDao.deleteByIds(stale.map { it.id })
        }

        private suspend fun uploadFreshRecords(fresh: List<TelemetryEventEntity>): Result<Unit> {
            val uploadResult = otlpClient.uploadBatch(fresh)
            if (uploadResult.isFailure) {
                loggingPort.warning(
                    TAG,
                    "Telemetry upload failed: ${TelemetryPiiScrubber.scrub(uploadResult.exceptionOrNull()?.message).orEmpty()}",
                )
                return Result.failure(uploadResult.exceptionOrNull() ?: IllegalStateException("Telemetry upload failed"))
            }
            telemetryEventDao.markUploaded(fresh.map { it.id })
            telemetryEventDao.deleteUploaded()
            return Result.success(Unit)
        }

        private companion object {
            const val TAG = "TelemetryUploadAdapter"
            const val BATCH_SIZE = 100
        }
    }

package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadPort
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [TelemetryUploadPort] adapter (ENC-262): owns pending-batch upload
 * and acknowledgement against Room storage + the OTLP transport.
 */
@Singleton
class TelemetryUploadAdapter
    @Inject
    constructor(
        private val telemetryEventDao: TelemetryEventDao,
        private val otlpClient: TelemetryOtlpClient,
        private val loggingPort: LoggingPort,
    ) : TelemetryUploadPort {
        override suspend fun uploadPending(): Result<Unit> {
            var lastUploadedIds: Set<String>? = null
            while (true) {
                val batch = telemetryEventDao.getPendingUploads(BATCH_SIZE)
                if (batch.isEmpty()) {
                    return Result.success(Unit)
                }
                val batchIds = batch.map { it.id }.toSet()
                if (batchIds == lastUploadedIds) {
                    return Result.success(Unit)
                }
                val uploadResult = otlpClient.uploadBatch(batch)
                if (uploadResult.isFailure) {
                    loggingPort.warning(
                        TAG,
                        "Telemetry upload failed: ${TelemetryPiiScrubber.scrub(uploadResult.exceptionOrNull()?.message).orEmpty()}",
                    )
                    return Result.failure(uploadResult.exceptionOrNull() ?: IllegalStateException("Telemetry upload failed"))
                }
                telemetryEventDao.markUploaded(batchIds.toList())
                telemetryEventDao.deleteUploaded()
                lastUploadedIds = batchIds
            }
        }

        private companion object {
            const val TAG = "TelemetryUploadAdapter"
            const val BATCH_SIZE = 100
        }
    }

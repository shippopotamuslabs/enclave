package com.browntowndev.enclave.core.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.core.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.data.remote.telemetry.TelemetryOtlpClient
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

@HiltWorker
class TelemetryUploadWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val telemetryEventDao: TelemetryEventDao,
        private val otlpClient: TelemetryOtlpClient,
        private val loggingPort: LoggingPort,
        private val entitlementPort: EntitlementPort,
        private val errorTrackingGate: AutomaticErrorTrackingGate,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "TelemetryUploadWorker"
            const val BATCH_SIZE = 100
        }

        override suspend fun doWork(): ListenableWorker.Result {
            // Opted-out users and non-subscribers upload nothing: succeed without touching the DAO or transport.
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled() ||
                entitlementPort.entitlementState.value is EntitlementState.NotEntitled
            ) {
                return ListenableWorker.Result.success()
            }
            return try {
                uploadPendingEvents()
            } catch (error: CancellationException) {
                // ENC-269 (canon section 9): cancellation is not a failure.
                throw error
            } catch (error: Exception) {
                loggingPort.warning(TAG, "Telemetry upload worker failed: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}")
                ListenableWorker.Result.retry()
            }
        }

        private suspend fun uploadPendingEvents(): ListenableWorker.Result {
            var lastUploadedIds: Set<String>? = null
            while (true) {
                val batch = telemetryEventDao.getPendingUploads(BATCH_SIZE)
                if (batch.isEmpty()) {
                    return ListenableWorker.Result.success()
                }
                val batchIds = batch.map { it.id }.toSet()
                if (batchIds == lastUploadedIds) {
                    return ListenableWorker.Result.success()
                }
                val uploadResult = otlpClient.uploadBatch(batch)
                if (uploadResult.isFailure) {
                    loggingPort.warning(
                        TAG,
                        "Telemetry upload failed: ${TelemetryPiiScrubber.scrub(uploadResult.exceptionOrNull()?.message).orEmpty()}",
                    )
                    return ListenableWorker.Result.retry()
                }
                telemetryEventDao.markUploaded(batchIds.toList())
                telemetryEventDao.deleteUploaded()
                lastUploadedIds = batchIds
            }
        }
    }

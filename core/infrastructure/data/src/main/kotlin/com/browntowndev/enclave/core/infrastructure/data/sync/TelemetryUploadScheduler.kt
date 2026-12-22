package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TelemetryUploadScheduler
    @Inject
    constructor(
        private val workManager: WorkManager,
        private val config: TelemetryUploadConfig,
        private val entitlementPort: EntitlementPort,
        private val errorTrackingGate: AutomaticErrorTrackingGatePort,
    ) : TelemetryUploadSchedulerPort {
        override fun schedule() {
            if (!config.isConfigured) {
                return
            }
            if (isUploadBlocked()) {
                cancel()
                return
            }
            val constraints =
                Constraints
                    .Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

            // 1. One-time upload immediately on startup to flush any pending telemetry
            val oneTimeRequest =
                OneTimeWorkRequestBuilder<TelemetryUploadWorker>()
                    .setConstraints(constraints)
                    .build()
            workManager.enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                oneTimeRequest,
            )

            // 2. Periodic upload every 15 minutes
            val periodicRequest =
                PeriodicWorkRequestBuilder<TelemetryUploadWorker>(
                    UPLOAD_INTERVAL_MINUTES,
                    TimeUnit.MINUTES,
                ).setConstraints(constraints)
                    .build()
            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                periodicRequest,
            )
        }

        override fun triggerImmediateUpload() {
            if (!config.isConfigured || isUploadBlocked()) {
                return
            }
            val constraints =
                Constraints
                    .Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

            val oneTimeRequest =
                OneTimeWorkRequestBuilder<TelemetryUploadWorker>()
                    .setConstraints(constraints)
                    .build()

            workManager.enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                oneTimeRequest,
            )
        }

        override fun cancel() {
            workManager.cancelUniqueWork(WORK_NAME)
            workManager.cancelUniqueWork(ONE_TIME_WORK_NAME)
        }

        /**
         * Telemetry uploads only when the user has explicitly opted in and is not
         * [EntitlementState.NotEntitled].
         */
        private fun isUploadBlocked(): Boolean =
            !errorTrackingGate.isAutomaticErrorTrackingEnabled() ||
                entitlementPort.entitlementState.value is EntitlementState.NotEntitled

        companion object {
            const val WORK_NAME = "telemetry_upload"
            const val ONE_TIME_WORK_NAME = "telemetry_upload_one_time"
            private const val UPLOAD_INTERVAL_MINUTES = 15L
        }
    }

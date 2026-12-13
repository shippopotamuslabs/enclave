package com.browntowndev.enclave.core.infrastructure.data.cac

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * WorkManager-backed [CacIdleSessionSchedulerPort] (ENC-389): one unique
 * periodic check every 15 minutes. No network constraint: the daemon may
 * be on-loopback during development, and unreachable evaluations are
 * no-ops that the next run retries.
 */
@Singleton
class WorkManagerCacIdleSessionScheduler
    @Inject
    constructor(
        private val workManager: WorkManager,
    ) : CacIdleSessionSchedulerPort {
        override fun schedulePeriodicCheck() {
            val request =
                PeriodicWorkRequestBuilder<CacIdleSessionWorker>(
                    CHECK_INTERVAL_MINUTES,
                    TimeUnit.MINUTES,
                ).build()
            workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        private companion object {
            const val WORK_NAME = "cac_idle_session_check"
            const val CHECK_INTERVAL_MINUTES = 15L
        }
    }

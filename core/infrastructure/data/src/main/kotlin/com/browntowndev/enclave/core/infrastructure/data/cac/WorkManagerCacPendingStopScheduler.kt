package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.cac.CacPendingStopSchedulerPort
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** WorkManager-backed CacPendingStopSchedulerPort: unique work per chat, exponential backoff. */
@Singleton
class WorkManagerCacPendingStopScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : CacPendingStopSchedulerPort {
        override fun enqueue(chatId: String) {
            val request =
                OneTimeWorkRequestBuilder<CacSessionStopWorker>()
                    .setInputData(workDataOf(CacSessionStopWorker.KEY_CHAT_ID to chatId))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                    .build()
            WorkManager
                .getInstance(context)
                .enqueueUniqueWork(uniqueWorkName(chatId), ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        private companion object {
            const val BACKOFF_SECONDS = 30L

            fun uniqueWorkName(chatId: String): String = "cac-stop-$chatId"
        }
    }

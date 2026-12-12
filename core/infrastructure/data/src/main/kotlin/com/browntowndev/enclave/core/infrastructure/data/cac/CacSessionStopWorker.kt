package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Retries one tombstoned CAC session stop (ENC-388): the chat is already
 * deleted, so this is purely daemon cleanup. Clears the binding on success
 * and on SessionGone, retries with backoff while the daemon is unreachable,
 * and fails (leaving the tombstone) when the configured daemon no longer
 * matches the binding, so it never stops sessions on the wrong daemon.
 */
@HiltWorker
class CacSessionStopWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val lifecycleManager: CacSessionLifecycleManager,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val chatId = inputData.getString(KEY_CHAT_ID) ?: return Result.failure()
            return when (lifecycleManager.processPendingStop(chatId)) {
                CacPendingStopOutcome.Cleared -> Result.success()
                CacPendingStopOutcome.Retry -> Result.retry()
                CacPendingStopOutcome.Mismatch -> Result.failure()
            }
        }

        companion object {
            const val KEY_CHAT_ID = "cac_chat_id"
        }
    }

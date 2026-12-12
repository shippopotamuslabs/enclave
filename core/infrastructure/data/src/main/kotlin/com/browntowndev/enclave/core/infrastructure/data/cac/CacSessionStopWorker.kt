package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.cac.CacPendingStopOutcome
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
        private val lifecycle: CacSessionLifecyclePort,
        private val loggingPort: LoggingPort,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val chatId = inputData.getString(KEY_CHAT_ID) ?: return Result.failure()
            val outcome = lifecycle.processPendingStop(chatId)
            loggingPort.debug(TAG, "Deferred CAC stop for chat $chatId finished with outcome $outcome")
            return when (outcome) {
                CacPendingStopOutcome.Cleared -> Result.success()
                CacPendingStopOutcome.Retry -> Result.retry()
                CacPendingStopOutcome.Mismatch -> Result.failure()
            }
        }

        companion object {
            const val TAG = "CacSessionStopWorker"
            const val KEY_CHAT_ID = "cac_chat_id"
        }
    }

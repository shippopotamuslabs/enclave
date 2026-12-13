package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Periodic idle check for bound CAC sessions (ENC-389): delegates the
 * decision to StopIdleCacSessionsUseCase (application layer owns policy;
 * this worker is transport only). Unreachable-daemon evaluations are
 * no-ops inside the use case, so a successful run simply means "checked";
 * unexpected failures retry with backoff and the next periodic run
 * re-evaluates regardless. Bindings are never force-closed from here.
 */
@HiltWorker
class CacIdleSessionWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val stopIdleCacSessionsUseCase: StopIdleCacSessionsUseCase,
        private val loggingPort: LoggingPort,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result =
            try {
                val stopped = stopIdleCacSessionsUseCase()
                loggingPort.debug(TAG, "CAC idle check finished; stopped $stopped session(s)")
                Result.success()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                loggingPort.warning(
                    TAG,
                    "CAC idle check failed (" + error.javaClass.simpleName + "); retrying",
                )
                Result.retry()
            }

        companion object {
            const val TAG = "CacIdleSessionWorker"
        }
    }

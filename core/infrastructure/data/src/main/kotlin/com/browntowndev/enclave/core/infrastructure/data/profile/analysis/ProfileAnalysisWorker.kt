package com.browntowndev.enclave.core.infrastructure.data.profile.analysis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.Keep
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.profile.RunProfileAnalysisUseCase
import com.browntowndev.enclave.core.infrastructure.data.R
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import kotlinx.coroutines.CancellationException

/**
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@Keep
@HiltWorker
class ProfileAnalysisWorker
    @AssistedInject
    constructor(
        @Assisted private val context: Context,
        @Assisted params: WorkerParameters,
        private val runProfileAnalysisUseCase: RunProfileAnalysisUseCase,
        private val loggingPort: LoggingPort,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : CoroutineWorker(context, params) {
        companion object {
            const val TAG = "ProfileAnalysisWorker"
            const val OPERATION_NAME = "profile.analysis"
            const val KEY_CORPUS_RUN_ID = "corpus_run_id"
            const val KEY_CONFIG_ID = "config_id"
            const val KEY_CURRENT_PASS = "current_pass"
            const val KEY_TOTAL_PASSES = "total_passes"
            const val KEY_STATUS = "status"
            const val KEY_ERROR = "error"
            const val CHANNEL_ID = "profile_analysis_channel"
            const val NOTIFICATION_ID = 2001
        }

        private var pendingFailure: WorkerFailureContext? = null

        override suspend fun doWork(): Result {
            pendingFailure = null
            val startedMs = clock.currentTimeMillis()
            val result = runWork()
            emitOutcomeFor(result, startedMs)
            return result
        }

        private suspend fun runWork(): Result {
            val corpusRunId = inputData.getString(KEY_CORPUS_RUN_ID)
            if (corpusRunId == null) {
                recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_corpus_run_id")
                return Result.failure()
            }
            val configId = inputData.getString(KEY_CONFIG_ID)
            if (configId == null) {
                recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_config_id")
                return Result.failure()
            }

            return try {
                ensureNotificationChannel()
                setForeground(buildForegroundInfo("Analysing your conversations…"))

                runProfileAnalysisUseCase(
                    corpusRunId = corpusRunId,
                    configId = ApiModelConfigurationId(configId),
                    onProgress = { current, total ->
                        setProgress(workDataOf(KEY_CURRENT_PASS to current, KEY_TOTAL_PASSES to total))
                        setForeground(buildForegroundInfo("Pass $current of $total…"))
                    },
                )
                Result.success(workDataOf(KEY_STATUS to "complete"))
            } catch (e: InferenceIOException) {
                handleRetry(e)
            } catch (e: IOException) {
                handleRetry(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errorType = DownloadHttpErrors.operationErrorType(e)
                recordFailure(errorType, "${errorType.code} after ${runAttemptCount + 1} attempts", e)
                Result.failure(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "Unknown error")))
            }
        }

        private fun handleRetry(e: Exception): Result {
            val errorType = DownloadHttpErrors.operationErrorType(e)
            recordFailure(errorType, "${errorType.code} after ${runAttemptCount + 1} attempts", e)
            return if (runAttemptCount < 3) {
                Result.retry()
            } else {
                Result.failure(
                    workDataOf(
                        KEY_STATUS to "failed",
                        KEY_ERROR to "Max retries exceeded: ${e.message}",
                    ),
                )
            }
        }

        private fun recordFailure(
            errorType: OperationErrorType,
            boundedMessage: String,
            throwable: Throwable? = null,
        ) {
            pendingFailure = WorkerFailureContext(errorType, boundedMessage, throwable)
        }

        private suspend fun emitOutcomeFor(
            result: Result,
            startedMs: Long,
        ) {
            WorkerOperationTelemetry.emitForResult(
                telemetryEventPort = telemetryEventPort,
                logger = loggingPort,
                tag = TAG,
                operationName = OPERATION_NAME,
                result = result,
                startedMs = startedMs,
                nowMs = clock.currentTimeMillis(),
                retryAttempt = runAttemptCount,
                pendingFailure = pendingFailure,
                retryFallbackMessage = "profile_analysis_retry",
                failureFallbackMessage = "profile_analysis_failed",
            )
        }

        private fun ensureNotificationChannel() {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Profile Analysis", NotificationManager.IMPORTANCE_LOW),
                )
            }
        }

        private fun buildForegroundInfo(text: String): ForegroundInfo {
            val notification = ProfileAnalysisNotificationFactory.build(context, text)
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                ForegroundInfo(NOTIFICATION_ID, notification)
            }
        }
    }

internal object ProfileAnalysisNotificationFactory {
    fun build(
        context: Context,
        text: String,
    ): Notification =
        NotificationCompat
            .Builder(context, ProfileAnalysisWorker.CHANNEL_ID)
            .setContentTitle("Building psychological profile")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setSilent(true)
            .build()
}

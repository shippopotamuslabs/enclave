package com.browntowndev.enclave.core.infrastructure.data.profile.analysis

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.Keep
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.profile.RunProfileAnalysisUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.R
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.infrastructure.data.telemetry.genericOperationErrorType
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.notifications.ForegroundNotificationChannels
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.io.IOException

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
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "profile_analysis_retry"

        override val telemetryFailureFallbackMessage: String = "profile_analysis_failed"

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

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            val corpusRunId = inputData.getString(KEY_CORPUS_RUN_ID)
            if (corpusRunId == null) {
                recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_corpus_run_id")
                return WorkerRunResult.failure()
            }
            val configId = inputData.getString(KEY_CONFIG_ID)
            if (configId == null) {
                recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_config_id")
                return WorkerRunResult.failure()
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
                WorkerRunResult.success(workDataOf(KEY_STATUS to "complete"))
            } catch (e: InferenceIOException) {
                handleRetry(recorder, e)
            } catch (e: IOException) {
                handleRetry(recorder, e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errorType = e.genericOperationErrorType()
                recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
                WorkerRunResult.failure(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "Unknown error")))
            }
        }

        private fun handleRetry(
            recorder: WorkerFailureRecorder,
            e: Exception,
        ): WorkerRunResult {
            val errorType = e.genericOperationErrorType()
            recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
            return if (runAttemptCount < 3) {
                WorkerRunResult.retry()
            } else {
                WorkerRunResult.failure(
                    workDataOf(
                        KEY_STATUS to "failed",
                        KEY_ERROR to "Max retries exceeded: ${e.message}",
                    ),
                )
            }
        }

        private fun ensureNotificationChannel() {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                ForegroundNotificationChannels.create(
                    mgr,
                    ForegroundNotificationChannels.Spec(
                        id = CHANNEL_ID,
                        name = "Profile Analysis",
                        importance = NotificationManager.IMPORTANCE_LOW,
                    ),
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

package com.browntowndev.enclave.core.infrastructure.data.download
import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class DownloadFinalizeWorkerDelegate(
    private val notificationManager: DownloadNotificationManager,
    private val logger: LoggingPort,
    private val outcomeDelegate: DownloadFinalizeWorkerOutcomeDelegate,
    private val applicationContext: Context,
    private val id: UUID,
    private val inputData: Data,
    private val setForeground: suspend (ForegroundInfo) -> Unit,
) {
    suspend fun promoteToForeground(recorder: WorkerFailureRecorder): WorkerRunResult? =
        try {
            notificationManager.createNotificationChannel()
            val cancelIntent =
                WorkManager
                    .getInstance(applicationContext)
                    .createCancelPendingIntent(id)
            setForeground(
                notificationManager.createForegroundInfo(
                    cancelPendingIntent = cancelIntent,
                    title = NOTIFICATION_TITLE,
                ),
            )
            null
        } catch (e: ForegroundServiceStartNotAllowedException) {
            logger.warning(DOWNLOAD_FINALIZE_TAG, "Foreground not allowed (app not in foreground), returning retry: ${e.message}")
            recorder.recordFailure(DownloadHttpErrors.operationErrorType(e), "foreground_not_allowed", e)
            WorkerRunResult.retry()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning(DOWNLOAD_FINALIZE_TAG, "Failed to promote finalize worker to foreground: ${e.message}")
            null
        }

    fun parseFinalizeInputs(recorder: WorkerFailureRecorder): FinalizeInputParse {
        val sessionId =
            inputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
                ?: return FinalizeInputParse.Failed(
                    outcomeDelegate.failWithError(
                        recorder,
                        "Missing required input: ${DownloadWorkKeys.KEY_SESSION_ID}",
                        failure = WorkerFailureContext(OperationErrorType.VALIDATION_FAILED, "missing_session_id"),
                    ),
                )

        val requestKindStr =
            inputData.getString(DownloadWorkKeys.KEY_REQUEST_KIND)
                ?: return FinalizeInputParse.Failed(
                    outcomeDelegate.failWithError(
                        recorder,
                        "Missing required input: ${DownloadWorkKeys.KEY_REQUEST_KIND}",
                        sessionId,
                        "",
                        failure = WorkerFailureContext(OperationErrorType.VALIDATION_FAILED, "missing_request_kind"),
                    ),
                )

        val requestKind =
            when (requestKindStr) {
                DownloadFinalizeWorker.REQUEST_INITIALIZE -> FinalizeDownloadUseCase.RequestKind.INITIALIZE
                DownloadFinalizeWorker.REQUEST_RESTORE -> FinalizeDownloadUseCase.RequestKind.RESTORE
                else ->
                    return FinalizeInputParse.Failed(
                        outcomeDelegate.failWithError(
                            recorder,
                            "Unknown request kind: $requestKindStr",
                            sessionId,
                            requestKindStr,
                            failure =
                                WorkerFailureContext(
                                    OperationErrorType.VALIDATION_FAILED,
                                    "unknown_request_kind",
                                ),
                        ),
                    )
            }

        return buildReadyFinalizeInputs(
            sessionId = sessionId,
            requestKindStr = requestKindStr,
            requestKind = requestKind,
        )
    }

    fun buildReadyFinalizeInputs(
        sessionId: String,
        requestKindStr: String,
        requestKind: FinalizeDownloadUseCase.RequestKind,
    ): FinalizeInputParse.Ready {
        val downloadedShasJson = inputData.getString(DownloadWorkKeys.KEY_DOWNLOADED_SHAS) ?: "[]"
        val localInstallShasJson = inputData.getString(DownloadWorkKeys.KEY_LOCAL_INSTALL_SHAS) ?: "[]"
        val downloadedShas = (parseShas(downloadedShasJson) + parseShas(localInstallShasJson)).distinct()
        val targetModelId =
            inputData.getString(DownloadWorkKeys.KEY_TARGET_MODEL_ID)?.let { LocalModelId(it) }
        val localOnly = inputData.getBoolean(DownloadWorkKeys.KEY_LOCAL_ONLY, false)
        val catalogSource =
            if (localOnly) {
                FinalizeDownloadUseCase.CatalogSource.PERSISTED_LOCAL_ONLY
            } else {
                FinalizeDownloadUseCase.CatalogSource.REMOTE_WITH_RETRY
            }
        val modelsDir =
            ModelDownloadDir(File(applicationContext.getExternalFilesDir(null), ModelConfig.MODELS_DIR).absolutePath)
        return FinalizeInputParse.Ready(
            FinalizeInputs(
                sessionId = sessionId,
                requestKindStr = requestKindStr,
                requestKind = requestKind,
                downloadedShas = downloadedShas,
                targetModelId = targetModelId,
                localOnly = localOnly,
                catalogSource = catalogSource,
                modelsDir = modelsDir,
            ),
        )
    }

    fun parseShas(json: String): List<String> =
        try {
            Json.decodeFromString(json)
        } catch (e: Exception) {
            logger.warning(DOWNLOAD_FINALIZE_TAG, "Failed to parse SHAs JSON: ${e.message}")
            emptyList()
        }
}

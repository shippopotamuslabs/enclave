package com.browntowndev.enclave.core.infrastructure.data.download
import android.content.Context
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Per-run inputs threaded through the outcome handlers, mirroring
 * DownloadFinalizeWorker's FinalizeInputs. Recorder and outcome stay
 * separate parameters at the handler boundaries.
 */
internal data class DownloadRunContext(
    val sessionId: String,
    val requestKind: String,
    val targetModelId: String?,
    val uniqueSpecs: List<DownloadFileSpec>,
)

internal const val MODEL_DOWNLOAD_WORKER_TAG = "ModelDownloadWorker"

internal val modelDownloadWorkerJson = Json { ignoreUnknownKeys = true }

// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class ModelDownloadWorkerDelegate(
    private val logger: LoggingPort,
    private val notificationManager: DownloadNotificationManager,
    private val progressTracker: DownloadProgressTracker,
    private val outcomeDelegateProvider: () -> ModelDownloadWorkerOutcomeDelegate,
    private val applicationContext: Context,
    private val id: UUID,
    private val setProgress: suspend (Data) -> Unit,
    private val setForegroundAsync: (ForegroundInfo) -> ListenableFuture<*>,
) {
    suspend fun runDownloadWithProgress(
        recorder: WorkerFailureRecorder,
        runContext: DownloadRunContext,
        targetDir: File,
        preservedFailures: Map<String, String>,
    ): WorkerRunResult =
        coroutineScope {
            val progressChannel = Channel<Unit>(Channel.CONFLATED)
            val progressCollector = launch { collectProgressUpdates(progressChannel) }

            try {
                val outcome =
                    outcomeDelegateProvider().executeDownload(
                        sessionId = runContext.sessionId,
                        uniqueSpecs = runContext.uniqueSpecs,
                        targetDir = ModelDownloadDir(targetDir.absolutePath),
                        preservedFailures = preservedFailures,
                        progressChannel = progressChannel,
                    )

                outcomeDelegateProvider().handleDownloadOutcome(
                    recorder = recorder,
                    outcome = outcome,
                    runContext = runContext,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                outcomeDelegateProvider().handleDownloadException(
                    e = e,
                    recorder = recorder,
                    sessionId = runContext.sessionId,
                    requestKind = runContext.requestKind,
                    targetModelId = runContext.targetModelId,
                )
            } finally {
                progressChannel.close()
                progressCollector.join()
            }
        }

    suspend fun collectProgressUpdates(progressChannel: Channel<Unit>) {
        for (ignored in progressChannel) {
            try {
                setProgress(progressTracker.serializeToWorkData())
                updateNotificationForeground()
                progressTracker.markProgressUpdated()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning(MODEL_DOWNLOAD_WORKER_TAG, "Failed to update progress: ${e.message}")
            }
        }
    }

    suspend fun trySetProgressOrLog(failureMessage: String) {
        try {
            setProgress(progressTracker.serializeToWorkData())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning(MODEL_DOWNLOAD_WORKER_TAG, "$failureMessage: ${e.message}")
        }
    }

    suspend fun updateNotificationForeground() {
        val snapshot = progressTracker.computeOverallProgress()
        val cancelIntent =
            WorkManager
                .getInstance(applicationContext)
                .createCancelPendingIntent(id)
        val foregroundInfo =
            notificationManager.createForegroundInfoForSnapshot(
                snapshot = snapshot,
                cancelPendingIntent = cancelIntent,
            )
        setForegroundAsync(foregroundInfo)
    }

    fun buildTerminalFailureMessage(
        progressTracker: DownloadProgressTracker,
        attempts: Int,
    ): String {
        val failed =
            progressTracker
                .getFileStates()
                .values
                .filter { it.status == FileStatus.FAILED }
        val firstFailure = failed.firstOrNull()
        return if (firstFailure != null) {
            val fileName = firstFailure.spec.localFileName
            val reason = firstFailure.error?.takeIf { it.isNotBlank() } ?: "Download failed"
            "Failed to download $fileName after $attempts attempts: $reason"
        } else {
            "Download failed after $attempts attempts"
        }
    }

    fun preservedFailures(): Map<String, String> =
        progressTracker
            .getFileStates()
            .filterValues { it.status == FileStatus.FAILED && DownloadHttpErrors.isNonRetryable(it.error) }
            .mapValues { (_, state) -> state.error ?: "Download failed" }
}

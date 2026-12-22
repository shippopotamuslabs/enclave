package com.browntowndev.enclave.core.infrastructure.data.download
import android.content.Context
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.util.formatBytesPair
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.google.common.util.concurrent.ListenableFuture
import java.util.UUID

internal data class FinalizeInputs(
    val sessionId: String,
    val requestKindStr: String,
    val requestKind: FinalizeDownloadUseCase.RequestKind,
    val downloadedShas: List<String>,
    val targetModelId: LocalModelId?,
    val localOnly: Boolean,
    val catalogSource: FinalizeDownloadUseCase.CatalogSource,
    val modelsDir: ModelDownloadDir,
)

internal sealed interface FinalizeInputParse {
    data class Ready(
        val inputs: FinalizeInputs,
    ) : FinalizeInputParse

    data class Failed(
        val result: WorkerRunResult,
    ) : FinalizeInputParse
}

internal const val DOWNLOAD_FINALIZE_TAG = "DownloadFinalizeWorker"

internal const val NOTIFICATION_TITLE = "Installing Models"

internal const val NOTIFICATION_UPDATE_INTERVAL_MS = 500L

// Request kinds (matching domain model)

internal class DownloadFinalizeWorkerProgressDelegate(
    private val notificationManager: DownloadNotificationManager,
    private val applicationContext: Context,
    private val id: UUID,
    private val setProgress: suspend (Data) -> Unit,
    private val setForegroundAsync: (ForegroundInfo) -> ListenableFuture<*>,
) {
    var lastNotificationUpdateMs = 0L

    suspend fun updateInstallProgress(
        displayName: String,
        bytesExtracted: Long,
        totalBytes: Long,
    ) {
        suspendRunCatching {
            setProgress(
                workDataOf(
                    DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                    com.browntowndev.enclave.domain.model.download.DownloadKey.POST_PROCESS_BYTES.key to bytesExtracted,
                    com.browntowndev.enclave.domain.model.download.DownloadKey.POST_PROCESS_TOTAL.key to totalBytes,
                ),
            )
        }
        updateExtractionNotification(displayName, bytesExtracted, totalBytes)
    }

    fun updateExtractionNotification(
        displayName: String,
        bytesExtracted: Long,
        totalBytes: Long,
    ) {
        val now = System.currentTimeMillis()
        val isComplete = totalBytes > 0 && bytesExtracted >= totalBytes
        if (!isComplete && now - lastNotificationUpdateMs < NOTIFICATION_UPDATE_INTERVAL_MS) return
        lastNotificationUpdateMs = now
        runCatching {
            val cancelIntent =
                WorkManager
                    .getInstance(applicationContext)
                    .createCancelPendingIntent(id)
            val progress =
                if (totalBytes > 0) {
                    (bytesExtracted.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
                } else {
                    0f
                }
            setForegroundAsync(
                notificationManager.createForegroundInfoForProgress(
                    progress = progress,
                    currentFile = "Unzipping $displayName",
                    subText = formatBytesPair(bytesExtracted, totalBytes),
                    cancelPendingIntent = cancelIntent,
                    title = NOTIFICATION_TITLE,
                ),
            )
        }
    }
}

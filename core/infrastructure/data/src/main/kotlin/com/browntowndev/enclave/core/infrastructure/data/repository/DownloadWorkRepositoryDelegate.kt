package com.browntowndev.enclave.core.infrastructure.data.repository
import androidx.work.WorkInfo
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadWorkKeys
import com.browntowndev.enclave.core.infrastructure.data.download.resolveDownloadWorkerStage
import kotlinx.coroutines.flow.firstOrNull

internal class DownloadWorkRepositoryDelegate {
    fun firstInState(
        workers: List<WorkInfo>,
        state: WorkInfo.State,
    ): WorkInfo? = workers.firstOrNull { it.state == state }

    fun firstInAnyState(
        workers: List<WorkInfo>,
        vararg states: WorkInfo.State,
    ): WorkInfo? = workers.firstOrNull { it.state in states }

    /**
     * Priority-3 preference (ENC-863): a cascade-failed dependent finalizer
     * has EMPTY output and must not shadow the downloader's session/error
     * output by list position.
     */
    fun firstFailedWithSessionOutput(workInfos: List<WorkInfo>): WorkInfo? =
        workInfos.firstOrNull {
            it.state == WorkInfo.State.FAILED &&
                !it.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID).isNullOrEmpty()
        }

    fun firstNonCancelled(workInfos: List<WorkInfo>): WorkInfo? =
        workInfos.firstOrNull { it.state != WorkInfo.State.CANCELLED }

    fun getStage(info: WorkInfo): String? =
        // Primary: class-name tags populated at enqueue time (always available before worker runs);
        // fallback: output/progress data (only available after the worker has run).
        resolveDownloadWorkerStage(
            tags = info.tags,
            outputStage = {
                runCatching { info.outputData.getString(DownloadWorkKeys.KEY_WORKER_STAGE) }.getOrNull()
            },
            progressStage = {
                runCatching { info.progress.getString(DownloadWorkKeys.KEY_WORKER_STAGE) }.getOrNull()
            },
        )
}

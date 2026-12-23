package com.browntowndev.enclave.core.infrastructure.data.download

/**
 * Resolves which worker in a download chain a work observation belongs to.
 *
 * Precedence: class-name tags (always set at enqueue, so available before
 * the worker runs) win over the stage recorded in output data, which wins
 * over progress data (both only set after the worker runs). The stage
 * providers are lazy so callers' tag hits never touch output/progress.
 * Shared by WorkProgressParser and DownloadWorkRepository, whose inputs
 * differ (observed work vs WorkInfo) but whose precedence must not drift.
 */
internal fun resolveDownloadWorkerStage(
    tags: Set<String>,
    outputStage: () -> String?,
    progressStage: () -> String?,
): String? {
    val tagStage =
        try {
            when {
                tags.any { it == ModelDownloadWorker::class.java.name } -> DownloadWorkKeys.STAGE_DOWNLOAD
                tags.any { it == DownloadFinalizeWorker::class.java.name } -> DownloadWorkKeys.STAGE_FINALIZE
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    return tagStage ?: outputStage() ?: progressStage()
}

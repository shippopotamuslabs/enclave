package com.browntowndev.enclave.application.port.download

import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.FileProgress

/**
 * Parses the latest observed download work into a progress update (ENC-21).
 * The WorkInfo-based parser lives in :core:infrastructure:data so ViewModels
 * never touch WorkManager types. Suspends so implementations observe the
 * work current at parse time instead of serving an asynchronously cached
 * snapshot that can lag the caller's own observation (ENC-863).
 */
interface DownloadProgressParserPort {
    suspend fun parseProgress(currentDownloads: List<FileProgress>): DownloadProgressUpdate?
}

package com.browntowndev.enclave.application.port.download

import com.browntowndev.enclave.domain.model.download.DownloadWorkRequest
import com.browntowndev.enclave.domain.model.download.LocalInstallWorkRequest

interface DownloadWorkSchedulerPort {
    /**
     * Enqueues a structured download work request.
     * This is the sole entry point for both startup and re-download scenarios.
     * @param request The structured download work request
     */
    fun enqueue(request: DownloadWorkRequest)

    /**
     * Enqueues local installation/extraction of already-present archives without network traffic.
     */
    fun enqueueLocalInstall(request: LocalInstallWorkRequest)

    /**
     * Cancels any pending unique download work.
     */
    fun cancel()

    /**
     * Cleans up any partial (.tmp) files in the models directory.
     */
    suspend fun cleanupTempFiles()
}

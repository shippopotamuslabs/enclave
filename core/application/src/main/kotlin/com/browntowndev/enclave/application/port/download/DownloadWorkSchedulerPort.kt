package com.browntowndev.enclave.application.port.download

import com.browntowndev.enclave.domain.model.download.DownloadWorkRequest

interface DownloadWorkSchedulerPort {
    /**
     * Enqueues a structured download and/or local-install work request.
     * This is the sole entry point for startup, mixed-batch, local-install, and re-download scenarios.
     * @param request The structured work request
     */
    fun enqueue(request: DownloadWorkRequest)

    /**
     * Cancels any pending unique download work.
     */
    fun cancel()

    /**
     * Cleans up any partial (.tmp) files in the models directory.
     */
    suspend fun cleanupTempFiles()
}

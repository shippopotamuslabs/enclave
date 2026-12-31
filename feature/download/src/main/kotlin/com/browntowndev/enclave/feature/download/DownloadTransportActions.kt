package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Pause/resume/cancel transport controls for [DownloadViewModel]
 * (ENC-1412). Owns the `downloadsStarted` guard the ViewModel's start
 * paths read, so pausing here resets the same guard they check.
 */
internal class DownloadTransportActions(
    private val orchestrator: ModelDownloadOrchestratorPort,
    private val scope: CoroutineScope,
) {
    @Volatile
    internal var downloadsStarted = false

    fun pauseDownloads() {
        DebugLog.i(DownloadViewModel.TAG, "User action: pause downloads")
        downloadsStarted = false
        orchestrator.pauseDownloads()
    }

    fun resumeDownloads() {
        DebugLog.i(DownloadViewModel.TAG, "User action: resume downloads")
        scope.launch { orchestrator.resumeDownloads() }
    }

    fun cancelDownloads() {
        DebugLog.i(DownloadViewModel.TAG, "User action: cancel downloads")
        scope.launch { orchestrator.cancelDownloads() }
    }
}

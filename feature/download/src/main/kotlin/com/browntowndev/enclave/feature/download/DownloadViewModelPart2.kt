package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import kotlinx.coroutines.launch

/**
 * Download actions split out of [DownloadViewModel] so the class stays
 * under the TooManyFunctions threshold (ENC-943).
 */

fun DownloadViewModel.downloadOptionalPack(packId: String) = coordinator.downloadPack(packId)

fun DownloadViewModel.retryOptionalPack(packId: String) = coordinator.downloadPack(packId)

fun DownloadViewModel.requestSkipOptionalPack(packId: String) = coordinator.requestSkip(packId)

fun DownloadViewModel.setRememberSkipDecision(remember: Boolean) = coordinator.setRememberSkipDecision(remember)

fun DownloadViewModel.dismissSkipOptionalPackSheet() = coordinator.dismissSkipSheet()

fun DownloadViewModel.confirmSkipOptionalPack() = coordinator.confirmSkip()

fun DownloadViewModel.pauseDownloads() {
    DebugLog.i(DownloadViewModel.TAG, "User action: pause downloads")
    downloadsStarted = false
    modelDownloadOrchestrator.pauseDownloads()
}

fun DownloadViewModel.resumeDownloads() {
    DebugLog.i(DownloadViewModel.TAG, "User action: resume downloads")
    vmScope.launch { modelDownloadOrchestrator.resumeDownloads() }
}

fun DownloadViewModel.cancelDownloads() {
    DebugLog.i(DownloadViewModel.TAG, "User action: cancel downloads")
    vmScope.launch { modelDownloadOrchestrator.cancelDownloads() }
}

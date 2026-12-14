package com.browntowndev.enclave.feature.download
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler

/** Recording [ViewModelErrorHandler] fake for the download test suites: the canonical :core:support:testing fake. */
typealias FakeViewModelErrorHandler = com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler

/** Recording [DownloadPlanRefresher] for the download test suites (ENC-28). */
class RecordingDownloadPlanRefresher : DownloadPlanRefresher {
    var refreshCount = 0
        private set

    override suspend fun refresh() {
        refreshCount++
    }
}

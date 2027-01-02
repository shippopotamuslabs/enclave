package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import kotlinx.coroutines.Job

/**
 * Mutable banner/start state shared by [CacSessionCoordinator] and its
 * collaborators (observer, binder). Owned by the coordinator; moved here
 * so collaborators read and write one holder instead of reaching into
 * coordinator fields.
 */
internal class CacSessionSharedState {
    var derivation = CacBannerDerivation()
    var lastBinding: CacChatBinding? = null
    var lastDerivedBanner: CacSessionBannerUi? = null
    var lastBannerPhase: CacSessionPhaseUi? = null
    var startJob: Job? = null
    var stopJob: Job? = null
}

/** Chooser-related jobs with one cancellation owner for sheet lifecycle events. */
internal class CacSessionChooserJobs {
    var bindJob: Job? = null
    var envLoadJob: Job? = null
    var repoLoadJob: Job? = null
    var repoConnectJob: Job? = null
    var branchesLoadJob: Job? = null
    var checkpointsLoadJob: Job? = null

    fun cancelChooserJobs() {
        bindJob?.cancel()
        bindJob = null
        envLoadJob?.cancel()
        envLoadJob = null
        repoLoadJob?.cancel()
        repoLoadJob = null
        repoConnectJob?.cancel()
        repoConnectJob = null
        cancelDrillDownJobs()
    }

    fun cancelDrillDownJobs() {
        branchesLoadJob?.cancel()
        branchesLoadJob = null
        checkpointsLoadJob?.cancel()
        checkpointsLoadJob = null
    }

    fun cancelRepoPickerJobs() {
        repoConnectJob?.cancel()
        repoConnectJob = null
        bindJob?.cancel()
        bindJob = null
    }
}

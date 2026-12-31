package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import kotlinx.coroutines.flow.update

/**
 * Cloud-reconciliation helpers split out of [MainViewModel] so the class stays under the
 * TooManyFunctions threshold (ENC-1031).
 */

/**
 * User declined the clobber. We stay signed in, leave Room intact, and skip cloud sync
 * for this session. The next cold-start unlock will re-detect and re-prompt.
 */
fun MainViewModel.cancelReconciliation() {
    pendingVaultReconciliationPayload = null
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready) {
            it.copy(
                pendingVaultReconciliation = null,
                cloudSyncDeferred = true,
            )
        } else {
            it
        }
    }
}

internal suspend fun MainViewModel.startCloudListenerIfEligible() {
    val ready = startupState.value as? AppStartupState.Ready ?: return
    if (ready.authState !is VaultAuthUiState.Authenticated) return
    if (ready.pendingVaultReconciliation != null || ready.cloudSyncDeferred) return
    startCloudSyncAndListen(initialUpload = false)
}

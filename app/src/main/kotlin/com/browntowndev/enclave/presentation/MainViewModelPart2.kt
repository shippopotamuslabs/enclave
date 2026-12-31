package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Unlock flow split out of [MainViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 *
 * ENC-1364 (3b-1): the AndroidKeyStore device key is always available, so startup needs
 * no password, metadata, or KDF.
 */
fun MainViewModel.unlockVault() {
    val ready = startupState.value as? AppStartupState.Ready
    if (ready?.isUnlocking == true) return
    val wasLocked = ready?.isVaultLocked == true

    vmScope.launch(
        errorHandler.appCoroutineExceptionHandler(
            "vault.unlock",
            "Failed to unlock vault",
            "Failed to unlock",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        setVaultUnlocking()

        try {
            initializeModelsIfNeeded()
            if ((startupState.value as? AppStartupState.Ready)?.pendingVaultReconciliation != null) return@launch
            if (vaultSession.isVaultLocked()) {
                mutableStartupStateFlow().update {
                    if (it is AppStartupState.Ready) it.copy(vaultErrorMessage = "Vault is locked. Try again.") else it
                }
                return@launch
            }
            commitVaultUnlocked()
            if (wasLocked) startSyncAfterRetryUnlock()
        } finally {
            clearVaultUnlockingAfterPasswordFailure()
        }
    }
}

/**
 * Retry path only: a transient keystore failure locked the pane, so a successful
 * unlock must also start the sync cold start never started.
 */
private suspend fun MainViewModel.startSyncAfterRetryUnlock() {
    if ((startupState.value as? AppStartupState.Ready)?.pendingVaultReconciliation == null) {
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) it.copy(cloudSyncDeferred = false) else it
        }
    }
    startCloudListenerIfEligible()
}

internal fun MainViewModel.setVaultUnlocking() {
            mutableStartupStateFlow().update {
                if (it is AppStartupState.Ready) it.copy(isUnlocking = true, vaultErrorMessage = null) else it
            }
        }

private fun MainViewModel.clearVaultUnlockingAfterPasswordFailure() {
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready && it.isUnlocking) {
            it.copy(isUnlocking = false)
        } else {
            it
        }
    }
}

internal fun MainViewModel.commitVaultUnlocked(transform: (AppStartupState.Ready) -> AppStartupState.Ready = { it }) {
    resumePendingIndexingOnLaunch()
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready) {
            transform(
                it.copy(
                    isVaultLocked = false,
                    vaultErrorMessage = if (it.cloudSyncDeferred) it.vaultErrorMessage else null,
                    isUnlocking = false,
                ),
            )
        } else {
            it
        }
    }
}

package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Unlock flow split out of [MainViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 *
 * ENC-1364 (3b-1): the AndroidKeyStore device key is always available, so startup needs
 * no password, metadata, or KDF. Parameters stay for the [UnlockVaultScreen] call site.
 */
fun MainViewModel.unlockVault(
    password: String,
    enableBiometric: Boolean = false,
) {
    if ((startupState.value as? AppStartupState.Ready)?.isUnlocking == true) return

    vmScope.launch(
        errorHandler.appCoroutineExceptionHandler(
            "vault.unlock",
            "Failed to unlock vault",
            "Failed to unlock",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        DebugLog.d(MainViewModel.TAG, "unlockVault: device-key unlock passwordSupplied=${password.isNotEmpty()} bio=$enableBiometric")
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
        } finally {
            clearVaultUnlockingAfterPasswordFailure()
        }
    }
}

internal fun MainViewModel.setVaultUnlocking() {
            mutableStartupStateFlow().update {
                if (it is AppStartupState.Ready) it.copy(isUnlocking = true, vaultErrorMessage = null) else it
            }
        }

private fun MainViewModel.clearVaultUnlockingAfterPasswordFailure() {
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready && it.isUnlocking) {
            it.copy(
                isUnlocking = false,
                unlockSyncProgress = null,
                unlockSyncStatus = null,
            )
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
                    unlockSyncProgress = null,
                    unlockSyncStatus = null,
                ),
            )
        } else {
            it
        }
    }
}

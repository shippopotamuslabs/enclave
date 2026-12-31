package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.application.usecase.security.VaultReconcileResult
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Cloud-sync start and account-switch wipe flow split out of [MainViewModel] so the class
 * stays under the TooManyFunctions threshold (ENC-1031, ENC-1372).
 */

private fun MainViewModel.markCloudSyncStarted() {
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready) {
            it.copy(
                cloudSyncDeferred = false,
                vaultErrorMessage = null,
            )
        } else {
            it
        }
    }
}

private fun MainViewModel.markCloudSyncStartFailed() {
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready) {
            it.copy(
                cloudSyncDeferred = true,
                vaultErrorMessage = "Failed to start cloud sync",
            )
        } else {
            it
        }
    }
}

internal suspend fun MainViewModel.startCloudSyncAndListen(initialUpload: Boolean): Boolean {
    val result = vaultReconciler.startSync(uploadLocalFirst = initialUpload)
    return when (result) {
        is VaultReconcileResult.SyncStarted -> {
            markCloudSyncStarted()
            true
        }
        is VaultReconcileResult.SyncSubscriptionRequired -> {
            markCloudSyncStarted()
            true
        }
        is VaultReconcileResult.SyncFailed -> {
            DebugLog.e(
                MainViewModel.TAG,
                "startCloudSyncAndListen: cloud sync worker failed: ${result.cause?.message}",
            )
            markCloudSyncStartFailed()
            false
        }
        is VaultReconcileResult.WipeFailedBeforeDestructive,
        is VaultReconcileResult.WipeFailedAfterDestructiveStart,
        -> {
            DebugLog.e(MainViewModel.TAG, "startCloudSyncAndListen: unexpected wipe result")
            markCloudSyncStartFailed()
            false
        }
    }
}

/**
 * User confirmed the account-switch wipe. Deletes local data on this device, then starts
 * the Firestore listener so this device re-populates from the new account.
 */
fun MainViewModel.confirmAccountSwitchWipe() {
    val ready = startupState.value as? AppStartupState.Ready ?: return
    if (!ready.pendingAccountSwitchWipe || ready.isUnlocking) return
    // ENC-1372: set synchronously before launching so a fast double-tap cannot
    // start a second wipe; every failure path below clears it again.
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready) it.copy(isUnlocking = true) else it
    }

    vmScope.launch(
        errorHandler.appCoroutineExceptionHandler(
            ViewModelOperationNames.VAULT_CLOUD_ADOPT,
            "Failed to delete local data for account switch",
            "Failed to delete local data",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        if (!runAccountSwitchWipe()) return@launch
        initializeModelsIfNeeded()
        // The wipe succeeded: local data now belongs to the signed-in account.
        val newOwnerUid =
            ((startupState.value as? AppStartupState.Ready)?.authState as? VaultAuthUiState.Authenticated)
                ?.user
                ?.uid
                ?: lastAuthenticatedUid
        if (newOwnerUid != null) {
            localDataOwner.setOwnerUid(newOwnerUid)
            ownerClaimAttemptedUid = newOwnerUid
        }
        pendingWipePreviousUid = null
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) {
                it.copy(
                    pendingAccountSwitchWipe = false,
                    localDataMayBeDeleted = false,
                    cloudSyncDeferred = false,
                    isVaultLocked = false,
                    vaultErrorMessage = null,
                    isUnlocking = false,
                )
            } else {
                it
            }
        }
    }
}

private suspend fun MainViewModel.runAccountSwitchWipe(): Boolean {
    // The wipe skips the local upload — Room is empty after clearAllData; nothing to push.
    return when (val result = vaultReconciler.confirmAccountSwitchWipe()) {
        is VaultReconcileResult.SyncStarted,
        is VaultReconcileResult.SyncSubscriptionRequired,
        -> {
            markCloudSyncStarted()
            true
        }
        is VaultReconcileResult.SyncFailed -> {
            // The wipe already deleted local data; only the sync start failed.
            reportVaultFailure("vault_sync_failed", result.cause, "Failed to start cloud sync")
            failAccountSwitchWipe("Failed to start cloud sync", localDataMayBeDeleted = true)
            false
        }
        is VaultReconcileResult.WipeFailedBeforeDestructive -> {
            reportVaultFailure(
                "vault_wipe_failed",
                result.cause,
                "Failed to delete local data on this device",
            )
            failAccountSwitchWipe("Failed to delete local data on this device", localDataMayBeDeleted = false)
            false
        }
        is VaultReconcileResult.WipeFailedAfterDestructiveStart -> {
            reportVaultFailure(
                "vault_wipe_failed",
                result.cause,
                "Failed to delete local data on this device",
            )
            failAccountSwitchWipe("Failed to delete local data on this device", localDataMayBeDeleted = true)
            false
        }
    }
}

private fun MainViewModel.failAccountSwitchWipe(
    vaultErrorMessage: String,
    localDataMayBeDeleted: Boolean,
) {
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready) {
            it.copy(
                isUnlocking = false,
                cloudSyncDeferred = true,
                localDataMayBeDeleted = localDataMayBeDeleted,
                vaultErrorMessage = vaultErrorMessage,
            )
        } else {
            it
        }
    }
}

/**
 * ENC-1372: records exactly one EXPECTED outcome for a returned confirm-wipe
 * failure, mirroring the settings `reportVaultSyncFailure` mapping
 * (`vault.reconcile`, bounded reason as dev message). The launch handler
 * never sees these returned variants, so recording here cannot double-emit.
 */
private fun MainViewModel.reportVaultFailure(
    reason: String,
    cause: Throwable?,
    userMessage: String,
) {
    val failureCause = cause ?: IllegalStateException(reason)
    errorHandler.handleExpected(
        operationName = "vault.reconcile",
        userMessage = userMessage,
        cause = failureCause,
        errorType = appFailureErrorType(failureCause),
        devMessage = reason,
    )
}

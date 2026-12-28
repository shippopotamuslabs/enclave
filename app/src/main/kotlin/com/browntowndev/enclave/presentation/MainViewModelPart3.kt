package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.application.usecase.security.VaultReconcileResult
import com.browntowndev.enclave.application.usecase.security.VaultReconciler
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Cloud-reconciliation flow split out of [MainViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

/**
 * Maps the shared [VaultReconciler] outcome to startup state. Sequencing lives in
 * the reconciler; this function only logs and records state:
 *  - sync started (or stopped cleanly by the entitlement gate) → clear deferred/error.
 *  - `RequiresClobber` → set `pendingVaultReconciliation` and **do not start
 *    sync** until the user explicitly confirms via [confirmAdoptCloud].
 *  - `PasswordMismatch` / detector failure → log only; the local unlock has already
 *    succeeded against the local wrappedDek so the user is functional locally.
 */
internal suspend fun MainViewModel.reconcileWithCloudIfNeeded(password: String) {
    val result =
        withUnlockSyncProgress {
            vaultReconciler.reconcile(password, dekAlreadyCached = true)
        }
    applyReconcileResult(result)
}

private fun MainViewModel.applyReconcileResult(result: VaultReconcileResult) {
    when (result) {
        is VaultReconcileResult.SyncStarted -> {
            logBootstrapCause(result.bootstrapCause)
            markCloudSyncStarted()
        }
        is VaultReconcileResult.SyncSubscriptionRequired -> {
            logBootstrapCause(result.bootstrapCause)
            markCloudSyncStarted()
        }
        is VaultReconcileResult.SyncFailed -> {
            logBootstrapCause(result.bootstrapCause)
            loggingPort.error(
                MainViewModel.TAG,
                "startCloudSyncAndListen: cloud sync worker failed: ${result.cause?.message}",
            )
            markCloudSyncStartFailed()
        }
        is VaultReconcileResult.DetectorFailed -> {
            loggingPort.error(MainViewModel.TAG, "reconcileWithCloudIfNeeded: detector failed; deferring sync this session")
        }
        is VaultReconcileResult.PasswordMismatch -> {
            loggingPort.error(
                MainViewModel.TAG,
                "reconcileWithCloudIfNeeded: password does not unwrap cloud DEK; deferring sync",
            )
            mutableStartupStateFlow().update {
                if (it is AppStartupState.Ready) it.copy(cloudSyncDeferred = true) else it
            }
        }
        is VaultReconcileResult.RequiresClobber -> {
            loggingPort.info(
                MainViewModel.TAG,
                "reconcileWithCloudIfNeeded: cloud DEK differs from local; awaiting user confirmation",
            )
            pendingVaultReconciliationPayload = result.payload
            mutableStartupStateFlow().update {
                if (it is AppStartupState.Ready) {
                    it.copy(pendingVaultReconciliation = PendingReconciliation())
                } else {
                    it
                }
            }
        }
        is VaultReconcileResult.UnlockFailed,
        is VaultReconcileResult.BootstrapFailed,
        is VaultReconcileResult.CreateVaultFailed,
        is VaultReconcileResult.VaultNotInitialized,
        is VaultReconcileResult.AdoptFailed,
        -> {
            // Unreachable with dekAlreadyCached = true; defer sync defensively.
            loggingPort.error(MainViewModel.TAG, "reconcileWithCloudIfNeeded: unexpected reconcile result")
            mutableStartupStateFlow().update {
                if (it is AppStartupState.Ready) it.copy(cloudSyncDeferred = true) else it
            }
        }
    }
}

private fun MainViewModel.logBootstrapCause(cause: Throwable?) {
    cause?.let { loggingPort.error(MainViewModel.TAG, "reconcileWithCloudIfNeeded: bootstrap failed", it) }
}

private fun MainViewModel.markCloudSyncStarted() {
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready) {
            it.copy(
                cloudSyncDeferred = false,
                vaultErrorMessage = null,
                unlockSyncProgress = null,
                unlockSyncStatus = null,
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
                unlockSyncProgress = null,
                unlockSyncStatus = null,
            )
        } else {
            it
        }
    }
}

private suspend fun <T> MainViewModel.withUnlockSyncProgress(block: suspend () -> T): T {
    val progressJob =
        vaultSession.syncProgress
            .onEach { progress ->
                mutableStartupStateFlow().update { state ->
                    if (state is AppStartupState.Ready) {
                        state.copy(
                            unlockSyncProgress = progress?.fraction,
                            unlockSyncStatus = progress?.status,
                        )
                    } else {
                        state
                    }
                }
            }.launchIn(vmScope)
    return try {
        block()
    } finally {
        progressJob.cancel()
    }
}

internal suspend fun MainViewModel.startCloudSyncAndListen(initialUpload: Boolean): Boolean {
    val result =
        withUnlockSyncProgress {
            vaultReconciler.startSync(uploadLocalFirst = initialUpload)
        }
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
            loggingPort.error(
                MainViewModel.TAG,
                "startCloudSyncAndListen: cloud sync worker failed: ${result.cause?.message}",
            )
            markCloudSyncStartFailed()
            false
        }
        else -> {
            loggingPort.error(MainViewModel.TAG, "startCloudSyncAndListen: unexpected sync result")
            markCloudSyncStartFailed()
            false
        }
    }
}

/**
 * User confirmed the destructive clobber. Runs the adopter (wipes Room, caches cloud
 * DEK, persists cloud metadata, clears the biometric Keystore alias) and then starts
 * the Firestore listener so Room re-populates from cloud.
 */
fun MainViewModel.confirmAdoptCloud() {
    val ready = startupState.value as? AppStartupState.Ready ?: return
    val pending = ready.pendingVaultReconciliation ?: return
    if (pending.isReconciling) return
    val payload = pendingVaultReconciliationPayload ?: return

    vmScope.launch(
        errorHandler.appCoroutineExceptionHandler(
            ViewModelOperationNames.VAULT_CLOUD_ADOPT,
            "Failed to adopt cloud vault",
            "Failed to replace local data with cloud",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) {
                it.copy(pendingVaultReconciliation = pending.copy(isReconciling = true))
            } else {
                it
            }
        }
        if (!runCloudAdoption(pending, payload)) return@launch
        initializeModelsIfNeeded()
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) {
                it.copy(pendingVaultReconciliation = null, cloudSyncDeferred = false)
            } else {
                it
            }
        }
    }
}

private suspend fun MainViewModel.runCloudAdoption(
    pending: PendingReconciliation,
    payload: VaultReconciliationOutcome.MismatchRequiresClobber,
): Boolean {
    // Adoption skips the local upload — Room is empty after clearAllData; nothing to push.
    val result =
        withUnlockSyncProgress {
            vaultReconciler.confirmAdoption(payload)
        }
    return when (result) {
        is VaultReconcileResult.SyncStarted,
        is VaultReconcileResult.SyncSubscriptionRequired,
        -> {
            markCloudSyncStarted()
            pendingVaultReconciliationPayload = null
            true
        }
        is VaultReconcileResult.SyncFailed -> {
            loggingPort.error(
                MainViewModel.TAG,
                "startCloudSyncAndListen: cloud sync worker failed: ${result.cause?.message}",
            )
            pendingVaultReconciliationPayload = null
            markCloudSyncStartFailed()
            failCloudAdoption(pending, null)
            false
        }
        is VaultReconcileResult.AdoptFailed -> {
            loggingPort.error(MainViewModel.TAG, "confirmAdoptCloud: adoption failed", result.cause)
            failCloudAdoption(pending, "Failed to replace local data with cloud")
            false
        }
        else -> {
            failCloudAdoption(pending, null)
            false
        }
    }
}

private fun MainViewModel.failCloudAdoption(
    pending: PendingReconciliation,
    vaultErrorMessage: String?,
) {
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready) {
            it.copy(
                pendingVaultReconciliation = pending.copy(isReconciling = false),
                vaultErrorMessage = vaultErrorMessage ?: it.vaultErrorMessage,
            )
        } else {
            it
        }
    }
}

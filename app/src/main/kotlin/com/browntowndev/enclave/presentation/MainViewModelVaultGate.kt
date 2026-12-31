package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Vault unlock, account-switch cancel, persisted-owner gate, and cloud-listener
 * helpers for [MainViewModel] (ENC-1377: consolidated from the former
 * MainViewModelPart2 and MainViewModelPart4 extension files; 10 functions,
 * under the TooManyFunctions file threshold of 11).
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
            if ((startupState.value as? AppStartupState.Ready)?.pendingAccountSwitchWipe == true) return@launch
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
    if ((startupState.value as? AppStartupState.Ready)?.pendingAccountSwitchWipe != true) {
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

/**
 * User declined the wipe. Signs out of the new account without deleting local data,
 * restores the previous account uid as the last authenticated uid, and stays locked.
 * The locked pane then shows Sign in; signing back in as the previous account is a
 * same-uid sign-in and unlocks normally. Sync stays deferred for this session.
 */
fun MainViewModel.cancelAccountSwitchWipe() {
    if ((startupState.value as? AppStartupState.Ready)?.pendingAccountSwitchWipe != true) return
    vmScope.launch(
        errorHandler.appCoroutineExceptionHandler(
            ViewModelOperationNames.AUTH_GOOGLE_SIGNIN,
            "Failed to sign out of the new account",
            "Failed to sign out",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        try {
            signOutWithoutLocalTeardownUseCase().getOrThrow()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep the confirmation up with the failure visible; the launch
            // handler above records exactly one outcome for this failure.
            mutableStartupStateFlow().update {
                if (it is AppStartupState.Ready) {
                    it.copy(
                        isVaultLocked = true,
                        vaultErrorMessage = "Failed to sign out",
                    )
                } else {
                    it
                }
            }
            throw e
        }
        lastAuthenticatedUid = pendingWipePreviousUid ?: lastAuthenticatedUid
        pendingWipePreviousUid = null
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) {
                it.copy(
                    pendingAccountSwitchWipe = false,
                    localDataMayBeDeleted = false,
                    cloudSyncDeferred = true,
                    isVaultLocked = true,
                    vaultErrorMessage = null,
                )
            } else {
                it
            }
        }
    }
}

internal suspend fun MainViewModel.startCloudListenerIfEligible() {
    val ready = startupState.value as? AppStartupState.Ready ?: return
    if (ready.authState !is VaultAuthUiState.Authenticated) return
    if (ready.pendingAccountSwitchWipe || ready.cloudSyncDeferred) return
    startCloudSyncAndListen(initialUpload = false)
}

internal data class ColdStartOwnerGate(
    val ownerGate: Boolean,
)

/**
 * ENC-1372: restore the account-switch gate from the persisted local-data owner.
 * An authenticated uid different from the owner (or a signed-out cold start with
 * an owner) starts locked with sync deferred; the auth collector below
 * re-applies the same rule on every emission.
 */
internal suspend fun MainViewModel.resolveColdStartOwnerGate(): ColdStartOwnerGate {
    val persistedOwner = localDataOwner.ownerUid()
    val currentAuth = getAuthStateUseCase().value
    val currentUid = (currentAuth as? AuthState.Authenticated)?.user?.uid
    if (persistedOwner != null && currentUid != null && currentUid != persistedOwner) {
        pendingWipePreviousUid = persistedOwner
    }
    val ownerGate =
        persistedOwner != null && currentUid != persistedOwner && currentAuth !is AuthState.Loading
    return ColdStartOwnerGate(ownerGate = ownerGate)
}

internal data class OwnerGateSnapshot(
    val persistedOwner: String?,
    val ownerMismatch: Boolean,
    val authenticatedMismatch: Boolean,
)

/**
 * ENC-1372: persisted-owner gate for one auth emission. Also claims ownership
 * once for a fresh/legacy sign-in when no owner is persisted yet.
 */
internal suspend fun MainViewModel.ownerGateFor(authenticatedUid: String?): OwnerGateSnapshot {
    val persistedOwner = localDataOwner.ownerUid()
    if (authenticatedUid != null && persistedOwner == null && ownerClaimAttemptedUid != authenticatedUid) {
        ownerClaimAttemptedUid = authenticatedUid
        vmScope.launch { localDataOwner.setOwnerUid(authenticatedUid) }
    }
    val mismatch =
        persistedOwner != null && authenticatedUid != null && authenticatedUid != persistedOwner
    if (mismatch && pendingWipePreviousUid == null) pendingWipePreviousUid = persistedOwner
    return OwnerGateSnapshot(
        persistedOwner = persistedOwner,
        ownerMismatch = mismatch,
        authenticatedMismatch = mismatch,
    )
}

/**
 * A pending wipe (or persisted-owner mismatch) wins over a cached DEK. A
 * signed-out state stays locked only while this session is already gated
 * (pending, or sync deferred by the cold-start owner gate / a cancel), so a
 * plain sign-out with a cached DEK keeps its unlocked local session.
 */
internal fun nextVaultLocked(
    state: AppStartupState.Ready,
    gate: OwnerGateSnapshot,
    authenticatedUid: String?,
    dekCached: Boolean,
) : Boolean {
    val nextPending = state.pendingAccountSwitchWipe || gate.ownerMismatch
    val signedOutOwnerGate =
        gate.persistedOwner != null && authenticatedUid == null &&
            (state.pendingAccountSwitchWipe || state.cloudSyncDeferred)
    return when {
        nextPending || gate.authenticatedMismatch || signedOutOwnerGate -> true
        // Cached DEK is authoritative — auth token refresh must never re-lock an active session.
        dekCached -> false
        state.isUnlocking -> state.isVaultLocked
        else -> !dekCached
    }
}

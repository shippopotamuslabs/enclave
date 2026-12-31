package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Account-switch cancel, persisted-owner gate helpers, and cloud-listener helpers
 * split out of [MainViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031, ENC-1372).
 */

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

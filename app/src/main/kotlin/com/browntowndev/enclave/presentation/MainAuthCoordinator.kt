package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.usecase.update.AppUpdateResult
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns Google sign-in and the app-update check for [MainViewModel]
 * (ENC-1377: extracted into a collaborator the
 * ViewModel owns and delegates to).
 */
internal class MainAuthCoordinator(
    private val startupDeps: MainStartupDeps,
    private val vaultDeps: MainVaultDeps,
    private val stateHolder: MainStartupStateHolder,
    private val errorHandler: ViewModelErrorHandler,
    private val scope: CoroutineScope,
    private val vaultGate: MainVaultGateActions,
) {
    /**
     * Runs the GitHub Releases update check off the critical startup path
     * (ENC-250). Never blocks app use and never surfaces failures: a quiet
     * check leaves the update state empty.
     */
    internal fun checkForAppUpdate() {
        scope.launch {
            val result = suspendRunCatching { startupDeps.checkForAppUpdateUseCase() }.getOrNull() ?: return@launch
            if (result !is AppUpdateResult.UpdateAvailable) {
                return@launch
            }
            stateHolder.pendingUpdateRelease = result.release
            stateHolder.startupState.update { state ->
                if (state is AppStartupState.Ready) {
                    state.copy(
                        availableVersionName = result.release.versionName,
                        updateDownloadUrl = result.release.downloadUrl,
                    )
                } else {
                    state
                }
            }
        }
    }

    internal fun loginWithGoogle() {
        scope.launch(
            errorHandler.appCoroutineExceptionHandler(
                ViewModelOperationNames.AUTH_GOOGLE_SIGNIN,
                "Failed to sign in with Google",
                "Failed to sign in",
                classification = FailureClassification.EXPECTED,
            ),
        ) {
            val signedInProfile = startupDeps.loginWithGoogleUseCase().getOrThrow()
            val signedInUid = signedInProfile.uid
            stateHolder.lastAuthenticatedUid = signedInUid
            // ENC-1372: the persisted local-data owner decides the switch, so a sign-in
            // as a different account is gated even from a signed-out cold start.
            val isSwitch = vaultDeps.localDataOwner.isAccountSwitch(signedInUid)
            if (!isSwitch && !vaultDeps.vaultSession.isVaultLocked()) {
                preserveSessionAfterSignIn(signedInUid)
                return@launch
            }
            // Account switch or vault locked: drop any cached DEK, cancel sync work, and
            // lock. A switch also raises the wipe confirmation and records the owner as
            // the previous uid; a same/fresh sign-in claims ownership (sync starts after
            // the vault unlock retry on this locked path).
            vaultDeps.vaultReconciler.prepareForReauth()
            if (isSwitch) {
                stateHolder.pendingWipePreviousUid = vaultDeps.localDataOwner.ownerUid()
            } else {
                vaultDeps.localDataOwner.setOwnerUid(signedInUid)
                stateHolder.ownerClaimAttemptedUid = signedInUid
                stateHolder.pendingWipePreviousUid = null
            }
            stateHolder.startupState.update {
                if (it is AppStartupState.Ready) {
                    it.copy(
                        isVaultLocked = true,
                        vaultErrorMessage = null,
                        pendingAccountSwitchWipe = isSwitch,
                        localDataMayBeDeleted = false,
                        cloudSyncDeferred = true,
                    )
                } else {
                    it
                }
            }
        }
    }

    /**
     * Same-user (or fresh) sign-in finished after local unlock (slow OAuth): preserve
     * the session and claim local-data ownership where sync (re)starts.
     */
    private suspend fun preserveSessionAfterSignIn(signedInUid: String) {
        DebugLog.d(MainViewModel.TAG, "loginWithGoogle: same user vault already unlocked, preserving session")
        vaultDeps.localDataOwner.setOwnerUid(signedInUid)
        stateHolder.ownerClaimAttemptedUid = signedInUid
        stateHolder.pendingWipePreviousUid = null
        vaultGate.commitVaultUnlocked { it }
        stateHolder.startupState.update {
            if (it is AppStartupState.Ready) {
                it.copy(
                    cloudSyncDeferred = false,
                    vaultErrorMessage = null,
                    pendingAccountSwitchWipe = false,
                    localDataMayBeDeleted = false,
                )
            } else {
                it
            }
        }
        vaultGate.startCloudListenerIfEligible()
    }
}

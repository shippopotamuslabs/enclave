package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.toVaultAuthUiState
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
import com.browntowndev.enclave.application.usecase.update.AppUpdateResult
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Startup flow split out of [MainViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

internal fun MainViewModel.initializeApp() {
    vmScope.launch {
        val isLocked = vaultSession.isVaultLocked()
        val isBioPossible = vaultSession.isBiometricUnlockPossible(isLocked)

        DebugLog.d(MainViewModel.TAG, "initializeApp: isLocked=$isLocked, isBioPossible=$isBioPossible")

        try {
            val modelsResult =
                if (isLocked) {
                    null
                } else {
                    resumePendingIndexingOnLaunch()
                    // Suspends until network fetch, DB update, and cache init complete.
                    // Returns DownloadModelsResult with scan result to avoid duplicate scanning.
                    initializeModelsUseCase()
                }

            collectStartupState(
                modelsResult = modelsResult,
                initializationError = null,
                isVaultLocked = isLocked,
                isBiometricUnlockPossible = isBioPossible,
            )
            startColdStartSyncIfUnlocked(isLocked)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorHandler.handleAppExceptionalFailure(
                operationName = "app.initialize",
                cause = e,
                devMessage = "Critical failure during app initialization",
                userMessage = MainViewModel.MODEL_INITIALIZATION_ERROR,
            )
            collectStartupState(
                modelsResult = null,
                initializationError = MainViewModel.MODEL_INITIALIZATION_ERROR,
                isVaultLocked = isLocked,
                isBiometricUnlockPossible = isBioPossible,
            )
        }
    }
}

private fun MainViewModel.startColdStartSyncIfUnlocked(isLocked: Boolean) {
    if (isLocked) return
    vmScope.launch {
        startupState.first {
            val ready = it as? AppStartupState.Ready
            ready != null && !ready.isVaultLocked && ready.authState is VaultAuthUiState.Authenticated
        }
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready && it.pendingVaultReconciliation == null) it.copy(cloudSyncDeferred = false) else it
        }
        startCloudListenerIfEligible()
    }
}

private fun MainViewModel.collectOnboardingCompleted() {
    vaultSession.onboardingCompletedFlow.onEach { completed ->
        pendingOnboardingCompleted = completed
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) it.copy(onboardingCompleted = completed) else it
        }
    }.launchIn(vmScope)
}

private suspend fun MainViewModel.collectStartupState(
    modelsResult: DownloadModelsResult?,
    initializationError: String?,
    isVaultLocked: Boolean,
    isBiometricUnlockPossible: Boolean,
) {
    // Enclave Cloud default users defer local downloads (ENC-588 routing fix).
    getDefaultModelsUseCase().onEach { assignments ->
        val hasProvided =
            assignments.any {
                it.source == com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED
            }
        // Retain the latest reading: the defaults flow has no replay, so an
        // emission landing before Ready exists would otherwise be dropped
        // and Ready would start with hasProvidedDefault=false forever.
        pendingHasProvidedDefault = hasProvided
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) it.copy(hasProvidedDefault = hasProvided) else it
        }
    }.launchIn(vmScope)
    collectOnboardingCompleted()
    val onboardingCompleted = vaultSession.onboardingCompleted()
    getAuthStateUseCase().onEach { authState ->
        if (authState is AuthState.Authenticated) {
            lastAuthenticatedUid = authState.user.uid
        }
        val vaultAuthUiState = authState.toVaultAuthUiState()
        val dekCached = !vaultSession.isVaultLocked()
        val vaultLockedNow = !dekCached
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) {
                // Cached DEK is authoritative — auth token refresh must never re-lock an active session.
                // While unlock work is in flight, keep the gate state stable until commitVaultUnlocked().
                val nextVaultLocked =
                    when {
                        dekCached -> false
                        it.isUnlocking -> it.isVaultLocked
                        else -> vaultLockedNow
                    }
                it.copy(
                    authState = vaultAuthUiState,
                    isVaultLocked = nextVaultLocked,
                )
            } else {
                // An update check resolving before startup completes is
                // recorded in pendingUpdateRelease but its state update
                // no-ops while Loading — carry it into Ready so the
                // update is not lost.
                val pendingUpdate = pendingUpdateRelease
                val pendingProvided = pendingHasProvidedDefault
                AppStartupState.Ready(
                    authState = vaultAuthUiState,
                    modelsResult = modelsResult,
                    initializationError = initializationError,
                    isVaultLocked = isVaultLocked,
                    isBiometricUnlockPossible = isBiometricUnlockPossible,
                    onboardingCompleted = pendingOnboardingCompleted ?: onboardingCompleted,
                    availableVersionName = pendingUpdate?.versionName,
                    updateDownloadUrl = pendingUpdate?.downloadUrl,
                    hasProvidedDefault = pendingProvided ?: false,
                )
            }
        }
    }.launchIn(vmScope)
}

internal suspend fun MainViewModel.initializeModelsIfNeeded() {
    val readyState = startupState.value as? AppStartupState.Ready
    if (readyState?.modelsResult != null && readyState.initializationError == null) {
        return
    }

    try {
        val modelsResult = initializeModelsUseCase()
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) {
                it.copy(
                    modelsResult = modelsResult,
                    initializationError = null,
                )
            } else {
                it
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        errorHandler.handleAppExceptionalFailure(
            operationName = "app.initialize.models",
            cause = e,
            devMessage = "Failed to initialize models after vault unlock",
            userMessage = MainViewModel.MODEL_INITIALIZATION_ERROR,
        )
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) {
                it.copy(initializationError = MainViewModel.MODEL_INITIALIZATION_ERROR)
            } else {
                it
            }
        }
    }
}

internal fun MainViewModel.resumePendingIndexingOnLaunch() {
    vmScope.launch {
        suspendRunCatching { resumePendingIndexingUseCase() }
    }
}

/**
 * Runs the GitHub Releases update check off the critical startup path
 * (ENC-250). Never blocks app use and never surfaces failures: a quiet
 * check leaves the update state empty.
 */
internal fun MainViewModel.checkForAppUpdate() {
    vmScope.launch {
        val result = suspendRunCatching { checkForAppUpdateUseCase() }.getOrNull() ?: return@launch
        if (result !is AppUpdateResult.UpdateAvailable) {
            return@launch
        }
        pendingUpdateRelease = result.release
        mutableStartupStateFlow().update { state ->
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

fun MainViewModel.loginWithGoogle() {
    vmScope.launch(
        errorHandler.appCoroutineExceptionHandler(
            ViewModelOperationNames.AUTH_GOOGLE_SIGNIN,
            "Failed to sign in with Google",
            "Failed to sign in",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        val previousUid =
            ((startupState.value as? AppStartupState.Ready)?.authState as? VaultAuthUiState.Authenticated)
                ?.user
                ?.uid
                ?: lastAuthenticatedUid
        val signedInProfile = loginWithGoogleUseCase().getOrThrow()
        val uidChanged = previousUid != signedInProfile.uid
        lastAuthenticatedUid = signedInProfile.uid
        pendingVaultReconciliationPayload = null
        if (!uidChanged && !vaultSession.isVaultLocked()) {
            // Same-user sign-in finished after local unlock (slow OAuth). Preserve session.
            DebugLog.d(MainViewModel.TAG, "loginWithGoogle: same user vault already unlocked, preserving session")
            commitVaultUnlocked()
            mutableStartupStateFlow().update {
                if (it is AppStartupState.Ready) {
                    it.copy(
                        cloudSyncDeferred = false,
                        vaultErrorMessage = null,
                        pendingVaultReconciliation = null,
                    )
                } else {
                    it
                }
            }
            startCloudListenerIfEligible()
            return@launch
        }
        // UID changed or vault locked: drop any cached DEK and require password unlock + vault reconciliation.
        vaultReconciler.prepareForReauth()
        markUidChangedPayload(uidChanged)
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) {
                it.copy(
                    isVaultLocked = true,
                    isBiometricUnlockPossible = false,
                    vaultErrorMessage = null,
                    pendingVaultReconciliation = pendingForUidChange(uidChanged),
                    cloudSyncDeferred = true,
                )
            } else {
                it
            }
        }
    }
}

private fun MainViewModel.markUidChangedPayload(uidChanged: Boolean) {
    if (!uidChanged) return
    pendingVaultReconciliationPayload = VaultReconciliationOutcome.MismatchRequiresClobber(ByteArray(32), "", "", null)
}

private fun pendingForUidChange(uidChanged: Boolean): PendingReconciliation? = if (uidChanged) PendingReconciliation() else null

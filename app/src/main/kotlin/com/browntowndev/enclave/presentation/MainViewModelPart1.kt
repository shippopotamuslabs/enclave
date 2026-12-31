package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.toVaultAuthUiState
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.application.port.auth.AuthState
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
        val coldStartGate = resolveColdStartOwnerGate()
        val ownerGate = coldStartGate.ownerGate
        val isLocked = vaultSession.isVaultLocked() || ownerGate

        DebugLog.d(MainViewModel.TAG, "initializeApp: isLocked=$isLocked")

        try {
            val modelsResult = initialModelsResult(isLocked)

            collectStartupState(
                modelsResult = modelsResult,
                initializationError = null,
                isVaultLocked = isLocked,
                vaultErrorMessage = if (isLocked) LOCKED_VAULT_MESSAGE else null,
                cloudSyncDeferred = ownerGate,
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
                vaultErrorMessage = if (isLocked) LOCKED_VAULT_MESSAGE else null,
            )
        }
    }
}

private suspend fun MainViewModel.initialModelsResult(isLocked: Boolean): DownloadModelsResult? =
    if (isLocked) {
        null
    } else {
        resumePendingIndexingOnLaunch()
        // Suspends until network fetch, DB update, and cache init complete.
        // Returns DownloadModelsResult with scan result to avoid duplicate scanning.
        initializeModelsUseCase()
    }

private fun MainViewModel.startColdStartSyncIfUnlocked(isLocked: Boolean) {
    if (isLocked) return
    vmScope.launch {
        startupState.first {
            val ready = it as? AppStartupState.Ready
            ready != null && !ready.isVaultLocked && ready.authState is VaultAuthUiState.Authenticated
        }
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready && !it.pendingAccountSwitchWipe) it.copy(cloudSyncDeferred = false) else it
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

internal const val LOCKED_VAULT_MESSAGE = "The device key is unavailable. Your data is not shown."

private suspend fun MainViewModel.collectStartupState(
    modelsResult: DownloadModelsResult?,
    initializationError: String?,
    isVaultLocked: Boolean,
    vaultErrorMessage: String?,
    cloudSyncDeferred: Boolean = false,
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
        val authenticatedUid = (authState as? AuthState.Authenticated)?.user?.uid
        if (authState is AuthState.Authenticated) {
            lastAuthenticatedUid = authState.user.uid
        }
        val gate = ownerGateFor(authenticatedUid)
        val vaultAuthUiState = authState.toVaultAuthUiState()
        val dekCached = !vaultSession.isVaultLocked()
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) {
                it.copy(
                    authState = vaultAuthUiState,
                    isVaultLocked = nextVaultLocked(it, gate, authenticatedUid, dekCached),
                    pendingAccountSwitchWipe = it.pendingAccountSwitchWipe || gate.ownerMismatch,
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
                    vaultErrorMessage = vaultErrorMessage,
                    isVaultLocked = isVaultLocked || gate.ownerMismatch,
                    pendingAccountSwitchWipe = gate.ownerMismatch,
                    cloudSyncDeferred = cloudSyncDeferred || gate.ownerMismatch,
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
        val signedInProfile = loginWithGoogleUseCase().getOrThrow()
        val signedInUid = signedInProfile.uid
        lastAuthenticatedUid = signedInUid
        // ENC-1372: the persisted local-data owner decides the switch, so a sign-in
        // as a different account is gated even from a signed-out cold start.
        val isSwitch = localDataOwner.isAccountSwitch(signedInUid)
        if (!isSwitch && !vaultSession.isVaultLocked()) {
            preserveSessionAfterSignIn(signedInUid)
            return@launch
        }
        // Account switch or vault locked: drop any cached DEK, cancel sync work, and
        // lock. A switch also raises the wipe confirmation and records the owner as
        // the previous uid; a same/fresh sign-in claims ownership (sync starts after
        // the vault unlock retry on this locked path).
        vaultReconciler.prepareForReauth()
        if (isSwitch) {
            pendingWipePreviousUid = localDataOwner.ownerUid()
        } else {
            localDataOwner.setOwnerUid(signedInUid)
            ownerClaimAttemptedUid = signedInUid
            pendingWipePreviousUid = null
        }
        mutableStartupStateFlow().update {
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
private suspend fun MainViewModel.preserveSessionAfterSignIn(signedInUid: String) {
    DebugLog.d(MainViewModel.TAG, "loginWithGoogle: same user vault already unlocked, preserving session")
    localDataOwner.setOwnerUid(signedInUid)
    ownerClaimAttemptedUid = signedInUid
    pendingWipePreviousUid = null
    commitVaultUnlocked()
    mutableStartupStateFlow().update {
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
    startCloudListenerIfEligible()
}


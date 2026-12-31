package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.usecase.security.VaultSessionInteractor
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.toVaultAuthUiState
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal const val LOCKED_VAULT_MESSAGE = "The device key is unavailable. Your data is not shown."

/**
 * Owns the cold-start and auth-collection flow for [MainViewModel]
 * (ENC-1377: extracted into a collaborator the
 * ViewModel owns and delegates to; the startup flow, onboarding and
 * provided-default collectors, and model initialization live here).
 */
internal class MainStartupCoordinator(
    private val startupDeps: MainStartupDeps,
    private val vaultSession: VaultSessionInteractor,
    private val stateHolder: MainStartupStateHolder,
    private val errorHandler: ViewModelErrorHandler,
    private val scope: CoroutineScope,
    private val vaultGate: MainVaultGateActions,
) {
    internal fun initializeApp() {
        scope.launch {
            val coldStartGate = vaultGate.resolveColdStartOwnerGate()
            val ownerGate = coldStartGate.ownerGate
            val isLocked = vaultSession.isVaultLocked() || ownerGate

            DebugLog.d(MainViewModel.TAG, "initializeApp: isLocked=$isLocked")

            try {
                // ENC-1349: model init must finish before sync starts. Both lanes write
                // local_models, local_model_configurations, and default_models (sync
                // claim/upsert/soft-delete vs registry upsert/prune/clearDefault), so
                // overlap races sha-based id reuse, pending_sync claims, and the
                // planner's soft-deleted snapshot. Sync still overlaps the Ready
                // commit via startColdStartSyncIfUnlocked below (ENC-1348).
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

    private suspend fun initialModelsResult(isLocked: Boolean): DownloadModelsResult? =
        if (isLocked) {
            null
        } else {
            resumePendingIndexingOnLaunch()
            // Suspends until network fetch, DB update, and cache init complete.
            // Returns DownloadModelsResult with scan result to avoid duplicate scanning.
            startupDeps.initializeModelsUseCase()
        }

    private fun startColdStartSyncIfUnlocked(isLocked: Boolean) {
        if (isLocked) return
        scope.launch {
            stateHolder.startupState.first {
                val ready = it as? AppStartupState.Ready
                ready != null && !ready.isVaultLocked && ready.authState is VaultAuthUiState.Authenticated
            }
            stateHolder.startupState.update {
                if (it is AppStartupState.Ready && !it.pendingAccountSwitchWipe) it.copy(cloudSyncDeferred = false) else it
            }
            vaultGate.startCloudListenerIfEligible()
        }
    }

    private fun collectOnboardingCompleted() {
        vaultSession.onboardingCompletedFlow.onEach { completed ->
            stateHolder.pendingOnboardingCompleted = completed
            stateHolder.startupState.update {
                if (it is AppStartupState.Ready) it.copy(onboardingCompleted = completed) else it
            }
        }.launchIn(scope)
    }

    private suspend fun collectStartupState(
        modelsResult: DownloadModelsResult?,
        initializationError: String?,
        isVaultLocked: Boolean,
        vaultErrorMessage: String?,
        cloudSyncDeferred: Boolean = false,
    ) {
        // Enclave Cloud default users defer local downloads (ENC-588 routing fix).
        startupDeps.getDefaultModelsUseCase().onEach { assignments ->
            val hasProvided =
                assignments.any {
                    it.source == com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED
                }
            // Retain the latest reading: the defaults flow has no replay, so an
            // emission landing before Ready exists would otherwise be dropped
            // and Ready would start with hasProvidedDefault=false forever.
            stateHolder.pendingHasProvidedDefault = hasProvided
            stateHolder.startupState.update {
                if (it is AppStartupState.Ready) it.copy(hasProvidedDefault = hasProvided) else it
            }
        }.launchIn(scope)
        collectOnboardingCompleted()
        val onboardingCompleted = vaultSession.onboardingCompleted()
        startupDeps.getAuthStateUseCase().onEach { authState ->
            val authenticatedUid = (authState as? AuthState.Authenticated)?.user?.uid
            if (authState is AuthState.Authenticated) {
                stateHolder.lastAuthenticatedUid = authState.user.uid
            }
            val gate = vaultGate.ownerGateFor(authenticatedUid)
            val vaultAuthUiState = authState.toVaultAuthUiState()
            val dekCached = !vaultSession.isVaultLocked()
            stateHolder.startupState.update {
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
                    val pendingUpdate = stateHolder.pendingUpdateRelease
                    val pendingProvided = stateHolder.pendingHasProvidedDefault
                    AppStartupState.Ready(
                        authState = vaultAuthUiState,
                        modelsResult = modelsResult,
                        initializationError = initializationError,
                        vaultErrorMessage = vaultErrorMessage,
                        isVaultLocked = isVaultLocked || gate.ownerMismatch,
                        pendingAccountSwitchWipe = gate.ownerMismatch,
                        cloudSyncDeferred = cloudSyncDeferred || gate.ownerMismatch,
                        onboardingCompleted = stateHolder.pendingOnboardingCompleted ?: onboardingCompleted,
                        availableVersionName = pendingUpdate?.versionName,
                        updateDownloadUrl = pendingUpdate?.downloadUrl,
                        hasProvidedDefault = pendingProvided ?: false,
                    )
                }
            }
        }.launchIn(scope)
    }

    internal suspend fun initializeModelsIfNeeded() {
        val readyState = stateHolder.startupState.value as? AppStartupState.Ready
        if (readyState?.modelsResult != null && readyState.initializationError == null) {
            return
        }

        try {
            val modelsResult = startupDeps.initializeModelsUseCase()
            stateHolder.startupState.update {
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
            stateHolder.startupState.update {
                if (it is AppStartupState.Ready) {
                    it.copy(initializationError = MainViewModel.MODEL_INITIALIZATION_ERROR)
                } else {
                    it
                }
            }
        }
    }

    internal fun resumePendingIndexingOnLaunch() {
        scope.launch {
            suspendRunCatching { startupDeps.resumePendingIndexingUseCase() }
        }
    }
}

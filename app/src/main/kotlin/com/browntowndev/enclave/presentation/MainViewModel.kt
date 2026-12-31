package com.browntowndev.enclave.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.update.LatestRelease
import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.download.InitializeModelsUseCase
import com.browntowndev.enclave.application.usecase.inference.ResumePendingIndexingUseCase
import com.browntowndev.enclave.application.usecase.auth.SignOutWithoutLocalTeardownUseCase
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.application.usecase.security.VaultSessionInteractor
import com.browntowndev.enclave.application.usecase.security.VaultReconciler
import com.browntowndev.enclave.application.usecase.update.CheckForAppUpdateUseCase
import com.browntowndev.enclave.application.usecase.update.DismissAppUpdateUseCase
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.presentation.navigation.Routes
import com.browntowndev.enclave.presentation.navigation.requiresDownloadScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AppStartupState {
    data object Loading : AppStartupState

    data class Ready(
        val authState: VaultAuthUiState,
        val modelsResult: DownloadModelsResult?,
        val initializationError: String? = null,
        val vaultErrorMessage: String? = null,
        val isUnlocking: Boolean = false,
        val isVaultLocked: Boolean = false,
        val pendingAccountSwitchWipe: Boolean = false,
        // ENC-1372: a wipe attempt already started deleting local data, so the
        // confirmation copy must not promise that cancelling keeps the data.
        val localDataMayBeDeleted: Boolean = false,
        val cloudSyncDeferred: Boolean = false,
        val onboardingCompleted: Boolean = true,
        val availableVersionName: String? = null,
        val updateDownloadUrl: String? = null,
        val hasProvidedDefault: Boolean = false,
    ) : AppStartupState {
        val initialRoute: String
            get() =
                when {
                    !onboardingCompleted -> Routes.ONBOARDING
                    modelsResult.requiresDownloadScreen(initializationError, hasProvidedDefault) -> Routes.MODEL_DOWNLOAD
                    else -> Routes.CHAT
                }
    }
}

@HiltViewModel
class MainViewModel
    @Inject
    constructor(
        private val startupDeps: MainStartupDeps,
        private val vaultDeps: MainVaultDeps,
        internal val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        internal val getAuthStateUseCase: GetAuthStateUseCase
            get() = startupDeps.getAuthStateUseCase

        internal val loginWithGoogleUseCase: LoginWithGoogleUseCase
            get() = startupDeps.loginWithGoogleUseCase

        internal val initializeModelsUseCase: InitializeModelsUseCase
            get() = startupDeps.initializeModelsUseCase

        internal val getDefaultModelsUseCase: com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
            get() = startupDeps.getDefaultModelsUseCase

        internal val resumePendingIndexingUseCase: ResumePendingIndexingUseCase
            get() = startupDeps.resumePendingIndexingUseCase

        internal val checkForAppUpdateUseCase: CheckForAppUpdateUseCase
            get() = startupDeps.checkForAppUpdateUseCase

        private val dismissAppUpdateUseCase: DismissAppUpdateUseCase
            get() = startupDeps.dismissAppUpdateUseCase

        internal val vaultSession: VaultSessionInteractor
            get() = vaultDeps.vaultSession

        internal val vaultReconciler: VaultReconciler
            get() = vaultDeps.vaultReconciler

        internal val signOutWithoutLocalTeardownUseCase: SignOutWithoutLocalTeardownUseCase
            get() = vaultDeps.signOutWithoutLocalTeardownUseCase

        internal val localDataOwner: LocalDataOwner
            get() = vaultDeps.localDataOwner

        internal val vmScope: CoroutineScope
            get() = viewModelScope

        companion object {
            internal const val TAG = "MainViewModel"
            internal const val MODEL_INITIALIZATION_ERROR = "Failed to initialize models"
        }

        internal val stateHolder = MainStartupStateHolder()

        internal var pendingWipePreviousUid: String?
            get() = stateHolder.pendingWipePreviousUid
            set(value) {
                stateHolder.pendingWipePreviousUid = value
            }
        internal var pendingUpdateRelease: LatestRelease?
            get() = stateHolder.pendingUpdateRelease
            set(value) {
                stateHolder.pendingUpdateRelease = value
            }
        internal var pendingHasProvidedDefault: Boolean?
            get() = stateHolder.pendingHasProvidedDefault
            set(value) {
                stateHolder.pendingHasProvidedDefault = value
            }
        internal var pendingOnboardingCompleted: Boolean?
            get() = stateHolder.pendingOnboardingCompleted
            set(value) {
                stateHolder.pendingOnboardingCompleted = value
            }
        internal var lastAuthenticatedUid: String?
            get() = stateHolder.lastAuthenticatedUid
            set(value) {
                stateHolder.lastAuthenticatedUid = value
            }
        internal var ownerClaimAttemptedUid: String?
            get() = stateHolder.ownerClaimAttemptedUid
            set(value) {
                stateHolder.ownerClaimAttemptedUid = value
            }

        private val vaultGateActions =
            MainVaultGateActions(
                resolveColdStartOwnerGate = { resolveColdStartOwnerGate() },
                ownerGateFor = { authenticatedUid -> ownerGateFor(authenticatedUid) },
                startCloudListenerIfEligible = { startCloudListenerIfEligible() },
                commitVaultUnlocked = { transform -> commitVaultUnlocked(transform) },
            )

        private val startupCoordinator =
            MainStartupCoordinator(
                startupDeps = startupDeps,
                vaultSession = vaultSession,
                stateHolder = stateHolder,
                errorHandler = errorHandler,
                scope = viewModelScope,
                vaultGate = vaultGateActions,
            )

        private val authCoordinator =
            MainAuthCoordinator(
                startupDeps = startupDeps,
                vaultDeps = vaultDeps,
                stateHolder = stateHolder,
                errorHandler = errorHandler,
                scope = viewModelScope,
                vaultGate = vaultGateActions,
            )

        private val cloudSyncCoordinator =
            MainCloudSyncCoordinator(
                vaultDeps = vaultDeps,
                stateHolder = stateHolder,
                errorHandler = errorHandler,
                scope = viewModelScope,
                initializeModelsIfNeeded = { startupCoordinator.initializeModelsIfNeeded() },
            )

        val startupState: StateFlow<AppStartupState> = stateHolder.startupState.asStateFlow()

        internal fun mutableStartupStateFlow(): MutableStateFlow<AppStartupState> =
            stateHolder.startupState

        init {
            startupCoordinator.initializeApp()
            authCoordinator.checkForAppUpdate()
        }

        fun loginWithGoogle() {
            authCoordinator.loginWithGoogle()
        }

        fun confirmAccountSwitchWipe() {
            cloudSyncCoordinator.confirmAccountSwitchWipe()
        }

        internal suspend fun initializeModelsIfNeeded() {
            startupCoordinator.initializeModelsIfNeeded()
        }

        internal fun resumePendingIndexingOnLaunch() {
            startupCoordinator.resumePendingIndexingOnLaunch()
        }

        internal suspend fun startCloudSyncAndListen(initialUpload: Boolean): Boolean =
            cloudSyncCoordinator.startCloudSyncAndListen(initialUpload)

        /**
         * Clears the update prompt and records the dismissal so this release is
         * not offered again. Wired to snackbar dismiss/timeout/close.
         */
        fun dismissAppUpdate() {
            val release = pendingUpdateRelease ?: return
            pendingUpdateRelease = null
            stateHolder.startupState.update { state ->
                if (state is AppStartupState.Ready) {
                    state.copy(availableVersionName = null, updateDownloadUrl = null)
                } else {
                    state
                }
            }
            viewModelScope.launch {
                suspendRunCatching { dismissAppUpdateUseCase(release.versionCode) }
            }
        }

        suspend fun refreshDownloadModels() {
            initializeModelsUseCase()
        }

    }

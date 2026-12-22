package com.browntowndev.enclave.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.toVaultAuthUiState
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.update.LatestRelease
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.download.InitializeModelsUseCase
import com.browntowndev.enclave.application.usecase.security.CreateVaultUseCase
import com.browntowndev.enclave.application.usecase.security.DecryptBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricDecryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricEncryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.StoreBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.inference.ResumePendingIndexingUseCase
import com.browntowndev.enclave.application.usecase.security.VaultSessionInteractor
import com.browntowndev.enclave.application.usecase.security.UnlockVaultUseCase
import com.browntowndev.enclave.application.usecase.security.VaultReconcileResult
import com.browntowndev.enclave.application.usecase.security.VaultReconciler
import com.browntowndev.enclave.application.usecase.update.AppUpdateResult
import com.browntowndev.enclave.application.usecase.update.CheckForAppUpdateUseCase
import com.browntowndev.enclave.application.usecase.update.DismissAppUpdateUseCase
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.presentation.navigation.Routes
import com.browntowndev.enclave.presentation.navigation.requiresDownloadScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.browntowndev.enclave.application.port.security.BiometricCipherHandle
import javax.inject.Inject

/**
 * Snapshot of a `MismatchRequiresClobber` outcome that the UI must surface a confirmation
 * dialog for. The raw cloud DEK payload is kept private in the ViewModel so the observable
 * state only carries the dialog mode.
 */
data class PendingReconciliation(
    val isReconciling: Boolean = false,
)

sealed interface AppStartupState {
    data object Loading : AppStartupState

    data class Ready(
        val authState: VaultAuthUiState,
        val modelsResult: DownloadModelsResult?,
        val initializationError: String? = null,
        val vaultErrorMessage: String? = null,
        val isUnlocking: Boolean = false,
        val isVaultLocked: Boolean = false,
        val isBiometricUnlockPossible: Boolean = false,
        val isBiometricEnrollmentPending: Boolean = false,
        val pendingVaultReconciliation: PendingReconciliation? = null,
        val cloudSyncDeferred: Boolean = false,
        val unlockSyncProgress: Float? = null,
        val unlockSyncStatus: String? = null,
        val onboardingCompleted: Boolean = true,
        val availableVersionName: String? = null,
        val updateDownloadUrl: String? = null,
    ) : AppStartupState {
        val initialRoute: String
            get() =
                when {
                    !onboardingCompleted -> Routes.ONBOARDING
                    modelsResult.requiresDownloadScreen(initializationError) -> Routes.MODEL_DOWNLOAD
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
        private val biometricDeps: MainBiometricDeps,
        internal val loggingPort: LoggingPort,
        internal val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        internal val getAuthStateUseCase: GetAuthStateUseCase
            get() = startupDeps.getAuthStateUseCase

        internal val loginWithGoogleUseCase: LoginWithGoogleUseCase
            get() = startupDeps.loginWithGoogleUseCase

        internal val initializeModelsUseCase: InitializeModelsUseCase
            get() = startupDeps.initializeModelsUseCase

        internal val resumePendingIndexingUseCase: ResumePendingIndexingUseCase
            get() = startupDeps.resumePendingIndexingUseCase

        internal val checkForAppUpdateUseCase: CheckForAppUpdateUseCase
            get() = startupDeps.checkForAppUpdateUseCase

        private val dismissAppUpdateUseCase: DismissAppUpdateUseCase
            get() = startupDeps.dismissAppUpdateUseCase

        internal val vaultSession: VaultSessionInteractor
            get() = vaultDeps.vaultSession

        internal val createVaultUseCase: CreateVaultUseCase
            get() = vaultDeps.createVaultUseCase

        internal val unlockVaultUseCase: UnlockVaultUseCase
            get() = vaultDeps.unlockVaultUseCase

        internal val vaultReconciler: VaultReconciler
            get() = vaultDeps.vaultReconciler

        internal val getBiometricEncryptCipherUseCase: GetBiometricEncryptCipherUseCase
            get() = biometricDeps.getBiometricEncryptCipherUseCase

        internal val getBiometricDecryptCipherUseCase: GetBiometricDecryptCipherUseCase
            get() = biometricDeps.getBiometricDecryptCipherUseCase

        internal val storeBiometricDekUseCase: StoreBiometricDekUseCase
            get() = biometricDeps.storeBiometricDekUseCase

        internal val decryptBiometricDekUseCase: DecryptBiometricDekUseCase
            get() = biometricDeps.decryptBiometricDekUseCase

        internal val vmScope: CoroutineScope
            get() = viewModelScope

        companion object {
            internal const val TAG = "MainViewModel"
            internal const val MODEL_INITIALIZATION_ERROR = "Failed to initialize models"
        }

        internal var pendingVaultReconciliationPayload: VaultReconciliationOutcome.MismatchRequiresClobber? = null
        internal var pendingUpdateRelease: LatestRelease? = null
        internal var lastAuthenticatedUid: String? = null
        private val _startupState = MutableStateFlow<AppStartupState>(AppStartupState.Loading)
        val startupState: StateFlow<AppStartupState> = _startupState.asStateFlow()

        internal fun mutableStartupStateFlow(): MutableStateFlow<AppStartupState> =
            _startupState

        init {
            initializeApp()
            checkForAppUpdate()
        }

        /**
         * Clears the update prompt and records the dismissal so this release is
         * not offered again. Wired to snackbar dismiss/timeout/close.
         */
        fun dismissAppUpdate() {
            val release = pendingUpdateRelease ?: return
            pendingUpdateRelease = null
            _startupState.update { state ->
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

        fun getBiometricEncryptCipher(): BiometricCipherHandle? = getBiometricEncryptCipherUseCase()

        fun cancelBiometricEnrollment() {
            commitVaultUnlocked { it.copy(isBiometricEnrollmentPending = false) }
        }

        fun getBiometricDecryptCipher(): BiometricCipherHandle? {
            val cipher = getBiometricDecryptCipherUseCase()
            if (cipher == null && vaultSession.hasBiometricSecureValue()) {
                loggingPort.error(
                    TAG,
                    "getBiometricDecryptCipher: Cipher is null but has secure value. Invalidate stale biometric credentials.",
                )
                invalidateStaleBiometricUnlock("Biometric key invalidated. Enter your vault password.")
            }
            return cipher
        }

        suspend fun refreshDownloadModels() {
            initializeModelsUseCase()
        }

    }

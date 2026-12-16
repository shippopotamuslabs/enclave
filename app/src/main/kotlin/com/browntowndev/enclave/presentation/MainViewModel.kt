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
import com.browntowndev.enclave.application.usecase.security.AdoptCloudVaultUseCase
import com.browntowndev.enclave.application.usecase.security.BootstrapCloudVaultFromLocalUseCase
import com.browntowndev.enclave.application.usecase.security.CreateVaultUseCase
import com.browntowndev.enclave.application.usecase.security.DecryptBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricDecryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricEncryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.StoreBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.security.VaultSessionInteractor
import com.browntowndev.enclave.application.usecase.security.DetectVaultReconciliationStateUseCase
import com.browntowndev.enclave.application.usecase.security.UnlockVaultUseCase
import com.browntowndev.enclave.application.usecase.update.AppUpdateResult
import com.browntowndev.enclave.application.usecase.update.CheckForAppUpdateUseCase
import com.browntowndev.enclave.application.usecase.update.DismissAppUpdateUseCase
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.presentation.navigation.Routes
import com.browntowndev.enclave.presentation.navigation.requiresDownloadScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.crypto.Cipher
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
@Suppress("MaxLineLength", "LongParameterList", "TooManyFunctions", "LargeClass")
class MainViewModel
    @Inject
    constructor(
        private val getAuthStateUseCase: GetAuthStateUseCase,
        private val loginWithGoogleUseCase: LoginWithGoogleUseCase,
        private val initializeModelsUseCase: InitializeModelsUseCase,
        private val vaultSession: VaultSessionInteractor,
        private val getBiometricEncryptCipherUseCase: GetBiometricEncryptCipherUseCase,
        private val getBiometricDecryptCipherUseCase: GetBiometricDecryptCipherUseCase,
        private val storeBiometricDekUseCase: StoreBiometricDekUseCase,
        private val decryptBiometricDekUseCase: DecryptBiometricDekUseCase,
        private val createVaultUseCase: CreateVaultUseCase,
        private val unlockVaultUseCase: UnlockVaultUseCase,
        private val detectVaultReconciliationStateUseCase: DetectVaultReconciliationStateUseCase,
        private val adoptCloudVaultUseCase: AdoptCloudVaultUseCase,
        private val bootstrapCloudVaultFromLocalUseCase: BootstrapCloudVaultFromLocalUseCase,
        private val loggingPort: LoggingPort,
        private val errorHandler: ViewModelErrorHandler,
        private val checkForAppUpdateUseCase: CheckForAppUpdateUseCase,
        private val dismissAppUpdateUseCase: DismissAppUpdateUseCase,
    ) : ViewModel() {
        companion object {
            private const val TAG = "MainViewModel"
            private const val MODEL_INITIALIZATION_ERROR = "Failed to initialize models"
        }

        private var pendingVaultReconciliationPayload: VaultReconciliationOutcome.MismatchRequiresClobber? = null
        private var pendingUpdateRelease: LatestRelease? = null
        private var lastAuthenticatedUid: String? = null
        private val _startupState = MutableStateFlow<AppStartupState>(AppStartupState.Loading)
        val startupState: StateFlow<AppStartupState> = _startupState.asStateFlow()

        init {
            initializeApp()
            checkForAppUpdate()
        }

        /**
         * Runs the GitHub Releases update check off the critical startup path
         * (ENC-250). Never blocks app use and never surfaces failures: a quiet
         * check leaves the update state empty.
         */
        private fun checkForAppUpdate() {
            viewModelScope.launch {
                val result = suspendRunCatching { checkForAppUpdateUseCase() }.getOrNull() ?: return@launch
                if (result !is AppUpdateResult.UpdateAvailable) {
                    return@launch
                }
                pendingUpdateRelease = result.release
                _startupState.update { state ->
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

        private fun initializeApp() {
            viewModelScope.launch {
                val isLocked = vaultSession.isVaultLocked()
                val isBioPossible = vaultSession.isBiometricUnlockPossible(isLocked)

                loggingPort.debug(TAG, "initializeApp: isLocked=$isLocked, isBioPossible=$isBioPossible")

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
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleExceptional(
                        operationName = "app.initialize",
                        cause = e,
                        devMessage = "Critical failure during app initialization",
                        userMessage = MODEL_INITIALIZATION_ERROR,
                    )
                    collectStartupState(
                        modelsResult = null,
                        initializationError = MODEL_INITIALIZATION_ERROR,
                        isVaultLocked = isLocked,
                        isBiometricUnlockPossible = isBioPossible,
                    )
                }
            }
        }

        private suspend fun collectStartupState(
            modelsResult: DownloadModelsResult?,
            initializationError: String?,
            isVaultLocked: Boolean,
            isBiometricUnlockPossible: Boolean,
        ) {
            val onboardingCompleted = vaultSession.onboardingCompleted()
            getAuthStateUseCase().collect { authState ->
                if (authState is AuthState.Authenticated) {
                    lastAuthenticatedUid = authState.user.uid
                }
                val vaultAuthUiState = authState.toVaultAuthUiState()
                val dekCached = !vaultSession.isVaultLocked()
                val vaultLockedNow = !dekCached
                _startupState.update {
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
                        AppStartupState.Ready(
                            authState = vaultAuthUiState,
                            modelsResult = modelsResult,
                            initializationError = initializationError,
                            isVaultLocked = isVaultLocked,
                            isBiometricUnlockPossible = isBiometricUnlockPossible,
                            onboardingCompleted = onboardingCompleted,
                            availableVersionName = pendingUpdate?.versionName,
                            updateDownloadUrl = pendingUpdate?.downloadUrl,
                        )
                    }
                }
            }
        }

        fun loginWithGoogle() {
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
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
                    loggingPort.debug(TAG, "loginWithGoogle: same user vault already unlocked, preserving session")
                    commitVaultUnlocked()
                    _startupState.update {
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
                vaultSession.clearCachedKey()
                vaultSession.stopCloudListening()
                _startupState.update {
                    if (it is AppStartupState.Ready) {
                        it.copy(
                            isVaultLocked = true,
                            isBiometricUnlockPossible = false,
                            vaultErrorMessage = null,
                            pendingVaultReconciliation = null,
                            cloudSyncDeferred = true,
                        )
                    } else {
                        it
                    }
                }
            }
        }

        fun unlockVault(
            password: String,
            enableBiometric: Boolean = false,
        ) {
            if ((startupState.value as? AppStartupState.Ready)?.isUnlocking == true) return

            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "vault.unlock",
                    "Failed to unlock vault",
                    "Failed to unlock",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                loggingPort.debug(TAG, "unlockVault: Attempting unlock")
                _startupState.update {
                    if (it is AppStartupState.Ready) it.copy(isUnlocking = true, vaultErrorMessage = null) else it
                }

                try {
                    val (saltBase64, salt) = vaultSession.resolveOrCreateSalt()

                    val wrappedDekBase64 = vaultSession.resolveWrappedDek()
                    val verificationCiphertext = vaultSession.resolveVerification()

                    if (wrappedDekBase64.isNullOrBlank()) {
                        // First-time vault creation: generate DEK, wrap with KEK, persist.
                        loggingPort.info(TAG, "unlockVault: No wrapped DEK found, creating new vault")
                        val createResult = createVaultUseCase(password, salt)
                        if (createResult.isFailure) {
                            loggingPort.error(TAG, "unlockVault: Failed to create vault", createResult.exceptionOrNull())
                            _startupState.update {
                                if (it is AppStartupState.Ready) it.copy(vaultErrorMessage = "Failed to initialize vault") else it
                            }
                            return@launch
                        }
                        val wrapped = createResult.getOrThrow()
                        val newWrappedBase64 = vaultSession.encodeBase64(wrapped)
                        // CreateVaultUseCase always derives at the current KDF count, so a
                        // pre-existing legacy salt string is re-encoded to declare it.
                        vaultSession.persistWrappedDek(newWrappedBase64, salt = vaultSession.currentEncodedSalt(saltBase64))
                        vaultSession.ensureVerificationStored(verificationCiphertext)
                    } else {
                        // Existing vault: derive KEK, unwrap DEK, cache.
                        val wrappedBytes = vaultSession.decodeBase64(wrappedDekBase64)
                        val unlockResult =
                            unlockVaultUseCase(
                                password,
                                salt,
                                wrappedBytes,
                                vaultSession.saltIterations(saltBase64),
                            )
                        if (unlockResult.isFailure) {
                            loggingPort.error(TAG, "unlockVault: Wrong password (DEK unwrap failed)", unlockResult.exceptionOrNull())
                            _startupState.update {
                                if (it is AppStartupState.Ready) it.copy(vaultErrorMessage = "Incorrect Vault Password") else it
                            }
                            return@launch
                        }

                        if (!verifyMagicOrFail(verificationCiphertext)) {
                            return@launch
                        }
                        vaultSession.ensureVerificationStored(verificationCiphertext)
                        // ENC-356 slice D: transparently upgrade legacy KDF parameters now
                        // that the password has proven correct. Failures keep the legacy
                        // material valid and never fail this unlock.
                        vaultSession.rewrapVaultIfNeeded(password, saltBase64, wrappedDekBase64)
                    }

                    loggingPort.debug(TAG, "unlockVault: Vault unlocked successfully")

                    val isAuthenticated =
                        (startupState.value as? AppStartupState.Ready)?.authState is VaultAuthUiState.Authenticated
                    if (isAuthenticated) {
                        // Reconcile before touching model defaults — Room may still hold ciphertext
                        // from a different DEK until sync/adoption completes.
                        reconcileWithCloudIfNeeded(password)
                    }

                    val readyAfterReconcile = startupState.value as? AppStartupState.Ready
                    val requestBiometricEnrollment = vaultSession.shouldRequestBiometricEnrollment(enableBiometric)
                    if (requestBiometricEnrollment) {
                        loggingPort.debug(TAG, "unlockVault: Biometric opt-in detected, requesting enrollment")
                        if (readyAfterReconcile?.pendingVaultReconciliation == null) {
                            initializeModelsIfNeeded()
                        }
                        _startupState.update {
                            if (it is AppStartupState.Ready) {
                                it.copy(
                                    isVaultLocked = true,
                                    vaultErrorMessage = null,
                                    isBiometricEnrollmentPending = true,
                                    isUnlocking = false,
                                    unlockSyncProgress = null,
                                    unlockSyncStatus = null,
                                )
                            } else {
                                it
                            }
                        }
                        return@launch
                    }

                    if (readyAfterReconcile?.pendingVaultReconciliation == null) {
                        initializeModelsIfNeeded()
                    }

                    // Open the main app only after model scan completes so DownloadViewModel receives
                    // a populated modelsResult and can auto-start downloads.
                    commitVaultUnlocked()
                } finally {
                    _startupState.update {
                        if (it is AppStartupState.Ready && it.isUnlocking) {
                            it.copy(
                                isUnlocking = false,
                                unlockSyncProgress = null,
                                unlockSyncStatus = null,
                            )
                        } else {
                            it
                        }
                    }
                }
            }
        }

        /**
         * Branches on the detector outcome:
         *  - `AlreadyMatching` / `NoLocalVault` → start cloud sync immediately.
         *  - `NoCloudVault` → bootstrap cloud from local, then start cloud sync.
         *  - `MismatchRequiresClobber` → set `pendingVaultReconciliation` and **do not start
         *    sync** until the user explicitly confirms via [confirmAdoptCloud].
         *  - `PasswordMismatch` → log only; the local unlock has already succeeded against the
         *    local wrappedDek so the user is functional locally.
         */
        private suspend fun reconcileWithCloudIfNeeded(password: String) {
            val outcome = detectVaultReconciliationStateUseCase(password).getOrNull()
            if (outcome == null) {
                loggingPort.error(TAG, "reconcileWithCloudIfNeeded: detector failed; deferring sync this session")
                return
            }
            when (outcome) {
                is VaultReconciliationOutcome.AlreadyMatching,
                is VaultReconciliationOutcome.NoLocalVault,
                -> {
                    startCloudSyncAndListen(initialUpload = true)
                }
                is VaultReconciliationOutcome.NoCloudVault -> {
                    val bootstrap = bootstrapCloudVaultFromLocalUseCase()
                    if (bootstrap.isFailure) {
                        loggingPort.error(
                            TAG,
                            "reconcileWithCloudIfNeeded: bootstrap failed",
                            bootstrap.exceptionOrNull(),
                        )
                    }
                    startCloudSyncAndListen(initialUpload = true)
                }
                is VaultReconciliationOutcome.MismatchRequiresClobber -> {
                    loggingPort.info(
                        TAG,
                        "reconcileWithCloudIfNeeded: cloud DEK differs from local; awaiting user confirmation",
                    )
                    pendingVaultReconciliationPayload = outcome
                    _startupState.update {
                        if (it is AppStartupState.Ready) {
                            it.copy(pendingVaultReconciliation = PendingReconciliation())
                        } else {
                            it
                        }
                    }
                }
                is VaultReconciliationOutcome.PasswordMismatch -> {
                    loggingPort.error(
                        TAG,
                        "reconcileWithCloudIfNeeded: password does not unwrap cloud DEK; deferring sync",
                    )
                    _startupState.update {
                        if (it is AppStartupState.Ready) it.copy(cloudSyncDeferred = true) else it
                    }
                }
            }
        }

        private suspend fun startCloudSyncAndListen(initialUpload: Boolean): Boolean {
            val progressJob =
                viewModelScope.launch {
                    vaultSession.syncProgress.collect { progress ->
                        _startupState.update { state ->
                            if (state is AppStartupState.Ready) {
                                state.copy(
                                    unlockSyncProgress = progress?.fraction,
                                    unlockSyncStatus = progress?.status,
                                )
                            } else {
                                state
                            }
                        }
                    }
                }

            val result = vaultSession.startInitialSync(initialUpload)
            progressJob.cancel()

            val isSuccess = result.isSuccess
            val failureMessage = result.exceptionOrNull()?.message

            if (isSuccess) {
                _startupState.update {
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
                return true
            }

            loggingPort.error(TAG, "startCloudSyncAndListen: cloud sync worker failed: $failureMessage")
            _startupState.update {
                if (it is AppStartupState.Ready) {
                    it.copy(
                        cloudSyncDeferred = true,
                        vaultErrorMessage = failureMessage ?: "Failed to start cloud sync",
                        unlockSyncProgress = null,
                        unlockSyncStatus = null,
                    )
                } else {
                    it
                }
            }
            return false
        }

        /**
         * User confirmed the destructive clobber. Runs the adopter (wipes Room, caches cloud
         * DEK, persists cloud metadata, clears the biometric Keystore alias) and then starts
         * the Firestore listener so Room re-populates from cloud.
         */
        fun confirmAdoptCloud() {
            val ready = startupState.value as? AppStartupState.Ready ?: return
            val pending = ready.pendingVaultReconciliation ?: return
            if (pending.isReconciling) return
            val payload = pendingVaultReconciliationPayload ?: return

            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    ViewModelOperationNames.VAULT_CLOUD_ADOPT,
                    "Failed to adopt cloud vault",
                    "Failed to replace local data with cloud",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                _startupState.update {
                    if (it is AppStartupState.Ready) {
                        it.copy(pendingVaultReconciliation = pending.copy(isReconciling = true))
                    } else {
                        it
                    }
                }
                val result = adoptCloudVaultUseCase(payload)
                if (result.isFailure) {
                    loggingPort.error(TAG, "confirmAdoptCloud: adoption failed", result.exceptionOrNull())
                    _startupState.update {
                        if (it is AppStartupState.Ready) {
                            it.copy(
                                pendingVaultReconciliation = pending.copy(isReconciling = false),
                                vaultErrorMessage = "Failed to replace local data with cloud",
                            )
                        } else {
                            it
                        }
                    }
                    return@launch
                }
                // Skip syncAllLocalDataToCloud — Room is empty after clearAllData; nothing to push.
                pendingVaultReconciliationPayload = null
                if (!startCloudSyncAndListen(initialUpload = false)) {
                    _startupState.update {
                        if (it is AppStartupState.Ready) {
                            it.copy(pendingVaultReconciliation = pending.copy(isReconciling = false))
                        } else {
                            it
                        }
                    }
                    return@launch
                }
                initializeModelsIfNeeded()
                _startupState.update {
                    if (it is AppStartupState.Ready) {
                        it.copy(pendingVaultReconciliation = null, cloudSyncDeferred = false)
                    } else {
                        it
                    }
                }
            }
        }

        /**
         * User declined the clobber. We stay signed in, leave Room intact, and skip cloud sync
         * for this session. The next cold-start unlock will re-detect and re-prompt.
         */
        fun cancelReconciliation() {
            pendingVaultReconciliationPayload = null
            _startupState.update {
                if (it is AppStartupState.Ready) {
                    it.copy(
                        pendingVaultReconciliation = null,
                        cloudSyncDeferred = true,
                    )
                } else {
                    it
                }
            }
        }

        private fun verifyMagicOrFail(verificationCiphertext: String?): Boolean {
            if (vaultSession.verifyMagic(verificationCiphertext)) return true
            loggingPort.error(TAG, "verifyMagicOrFail: Verification mismatch — DEK does not decrypt magic string")
            vaultSession.clearCachedKey()
            _startupState.update {
                if (it is AppStartupState.Ready) it.copy(vaultErrorMessage = "Incorrect Vault Password") else it
            }
            return false
        }

        private fun invalidateStaleBiometricUnlock(failureMessage: String) {
            loggingPort.error(TAG, "invalidateStaleBiometricUnlock: $failureMessage")
            vaultSession.clearKeyAndBiometricValue()
            _startupState.update {
                if (it is AppStartupState.Ready) {
                    it.copy(
                        isVaultLocked = true,
                        isBiometricUnlockPossible = false,
                        vaultErrorMessage = failureMessage,
                    )
                } else {
                    it
                }
            }
        }

        private suspend fun startCloudListenerIfEligible() {
            val ready = startupState.value as? AppStartupState.Ready ?: return
            if (ready.authState !is VaultAuthUiState.Authenticated) return
            if (ready.pendingVaultReconciliation != null || ready.cloudSyncDeferred) return
            startCloudSyncAndListen(initialUpload = false)
        }

        fun getBiometricEncryptCipher(): Cipher? = getBiometricEncryptCipherUseCase()

        /**
         * Persists the currently cached DEK behind the biometric-bound AndroidKeyStore key.
         */
        fun finalizeBiometricEnrollment(cipher: Cipher) {
            viewModelScope.launch {
                val dek = vaultSession.getCachedDek()
                if (dek == null) {
                    loggingPort.error(TAG, "finalizeBiometricEnrollment: vault is locked, cannot enroll")
                    _startupState.update {
                        if (it is AppStartupState.Ready) it.copy(isBiometricEnrollmentPending = false, isVaultLocked = false) else it
                    }
                    return@launch
                }
                val result = storeBiometricDekUseCase(dek, cipher)
                _startupState.update {
                    if (it is AppStartupState.Ready) {
                        val bioPossibleNow =
                            result.isSuccess && vaultSession.isBiometricAvailableWithSecureValue()
                        if (!result.isSuccess) {
                            loggingPort.error(
                                TAG,
                                "finalizeBiometricEnrollment: Failed to store wrapped DEK",
                                result.exceptionOrNull(),
                            )
                        }
                        it.copy(
                            isBiometricEnrollmentPending = false,
                            isBiometricUnlockPossible = bioPossibleNow || it.isBiometricUnlockPossible,
                            isVaultLocked = false,
                        )
                    } else {
                        it
                    }
                }
            }
        }

        fun cancelBiometricEnrollment() {
            _startupState.update {
                if (it is AppStartupState.Ready) {
                    it.copy(
                        isBiometricEnrollmentPending = false,
                        isVaultLocked = false,
                    )
                } else {
                    it
                }
            }
        }

        fun getBiometricDecryptCipher(): Cipher? {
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

        /**
         * Biometric unlock restores the local DEK cache after proving it still decrypts the
         * vault verification anchor (cloud first, then local). Full reconciliation (bootstrap,
         * clobber, initial upload) remains password-only. A stale biometric blob is cleared and
         * the user is asked for their vault password.
         */
        fun unlockWithBiometricCipher(cipher: Cipher) {
            if ((startupState.value as? AppStartupState.Ready)?.isUnlocking == true) return

            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "vault.unlock.biometric",
                    "Failed to unlock vault with biometrics",
                    "Failed to unlock",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                _startupState.update {
                    if (it is AppStartupState.Ready) it.copy(isUnlocking = true, vaultErrorMessage = null) else it
                }

                try {
                    val dek = decryptBiometricDekUseCase(cipher)
                    if (dek == null) {
                        loggingPort.error(TAG, "unlockWithBiometricCipher: Failed to unwrap DEK")
                        invalidateStaleBiometricUnlock(
                            "Could not unlock with biometrics. Enter your vault password.",
                        )
                        return@launch
                    }
                    val cached = vaultSession.cacheDek(dek)
                    if (cached.isFailure) {
                        loggingPort.error(
                            TAG,
                            "unlockWithBiometricCipher: Failed to cache DEK",
                            cached.exceptionOrNull(),
                        )
                        invalidateStaleBiometricUnlock(
                            "Could not unlock with biometrics. Enter your vault password.",
                        )
                        return@launch
                    }

                    val biometricFailureMessage =
                        "Could not unlock with biometrics. Enter your vault password."
                    if (!vaultSession.verifyMagic(vaultSession.resolveVerificationPreferCloud(), requireVerification = true)) {
                        invalidateStaleBiometricUnlock(biometricFailureMessage)
                        return@launch
                    }

                    initializeModelsIfNeeded()

                    _startupState.update {
                        if (it is AppStartupState.Ready) it.copy(isVaultLocked = false, vaultErrorMessage = null) else it
                    }
                    resumePendingIndexingOnLaunch()

                    startCloudListenerIfEligible()
                } finally {
                    _startupState.update {
                        if (it is AppStartupState.Ready) it.copy(isUnlocking = false) else it
                    }
                }
            }
        }

        suspend fun refreshDownloadModels() {
            initializeModelsUseCase()
        }

        private fun commitVaultUnlocked() {
            resumePendingIndexingOnLaunch()
            _startupState.update {
                if (it is AppStartupState.Ready) {
                    it.copy(
                        isVaultLocked = false,
                        vaultErrorMessage = if (it.cloudSyncDeferred) it.vaultErrorMessage else null,
                        isUnlocking = false,
                        unlockSyncProgress = null,
                        unlockSyncStatus = null,
                    )
                } else {
                    it
                }
            }
        }

        private fun resumePendingIndexingOnLaunch() {
            viewModelScope.launch {
                suspendRunCatching { vaultSession.resumePendingIndexing() }
            }
        }

        private suspend fun initializeModelsIfNeeded() {
            val readyState = startupState.value as? AppStartupState.Ready
            if (readyState?.modelsResult != null && readyState.initializationError == null) {
                return
            }

            try {
                val modelsResult = initializeModelsUseCase()
                _startupState.update {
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
                errorHandler.handleExceptional(
                    operationName = "app.initialize.models",
                    cause = e,
                    devMessage = "Failed to initialize models after vault unlock",
                    userMessage = MODEL_INITIALIZATION_ERROR,
                )
                _startupState.update {
                    if (it is AppStartupState.Ready) {
                        it.copy(initializationError = MODEL_INITIALIZATION_ERROR)
                    } else {
                        it
                    }
                }
            }
        }
    }

package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.application.usecase.security.CreateVaultUseCase
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Password-unlock flow split out of [MainViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun MainViewModel.unlockVault(
    password: String,
    enableBiometric: Boolean = false,
) {
    if ((startupState.value as? AppStartupState.Ready)?.isUnlocking == true) return

    vmScope.launch(
        errorHandler.coroutineExceptionHandler(
            "vault.unlock",
            "Failed to unlock vault",
            "Failed to unlock",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        loggingPort.debug(MainViewModel.TAG, "unlockVault: Attempting unlock")
        setVaultUnlocking()

        try {
            val (saltBase64, salt) = vaultSession.resolveOrCreateSalt()

            val wrappedDekBase64 = vaultSession.resolveWrappedDek()
            val verificationCiphertext = vaultSession.resolveVerification()

            val unlocked =
                if (wrappedDekBase64.isNullOrBlank()) {
                    // First-time vault creation: generate DEK, wrap with KEK, persist.
                    createNewVault(password, salt, saltBase64, verificationCiphertext)
                } else {
                    // Existing vault: derive KEK, unwrap DEK, cache.
                    unlockExistingVault(password, salt, saltBase64, wrappedDekBase64, verificationCiphertext)
                }
            if (!unlocked) return@launch

            loggingPort.debug(MainViewModel.TAG, "unlockVault: Vault unlocked successfully")
            finishPasswordUnlock(password, enableBiometric)
        } finally {
            clearVaultUnlockingAfterPasswordFailure()
        }
    }
}

internal fun MainViewModel.setVaultUnlocking() {
            mutableStartupStateFlow().update {
                if (it is AppStartupState.Ready) it.copy(isUnlocking = true, vaultErrorMessage = null) else it
            }
        }

private fun MainViewModel.clearVaultUnlockingAfterPasswordFailure() {
    mutableStartupStateFlow().update {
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

private suspend fun MainViewModel.createNewVault(
    password: String,
    salt: ByteArray,
    saltBase64: String,
    verificationCiphertext: String?,
): Boolean {
    loggingPort.info(MainViewModel.TAG, "unlockVault: No wrapped DEK found, creating new vault")
    val createResult = createVaultUseCase(password, salt)
    if (createResult.isFailure) {
        loggingPort.error(MainViewModel.TAG, "unlockVault: Failed to create vault", createResult.exceptionOrNull())
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) it.copy(vaultErrorMessage = "Failed to initialize vault") else it
        }
        return false
    }
    val wrapped = createResult.getOrThrow()
    val newWrappedBase64 = vaultSession.encodeBase64(wrapped)
    // CreateVaultUseCase always derives at the current KDF count, so a
    // pre-existing legacy salt string is re-encoded to declare it.
    vaultSession.persistWrappedDek(newWrappedBase64, salt = vaultSession.currentEncodedSalt(saltBase64))
    vaultSession.ensureVerificationStored(verificationCiphertext)
    return true
}

private suspend fun MainViewModel.unlockExistingVault(
    password: String,
    salt: ByteArray,
    saltBase64: String,
    wrappedDekBase64: String,
    verificationCiphertext: String?,
): Boolean {
    val wrappedBytes = vaultSession.decodeBase64(wrappedDekBase64)
    val unlockResult =
        unlockVaultUseCase(
            password,
            salt,
            wrappedBytes,
            vaultSession.saltIterations(saltBase64),
        )
    if (unlockResult.isFailure) {
        loggingPort.error(MainViewModel.TAG, "unlockVault: Wrong password (DEK unwrap failed)", unlockResult.exceptionOrNull())
        mutableStartupStateFlow().update {
            if (it is AppStartupState.Ready) it.copy(vaultErrorMessage = "Incorrect Vault Password") else it
        }
        return false
    }

    if (!verifyMagicOrFail(verificationCiphertext)) {
        return false
    }
    vaultSession.ensureVerificationStored(verificationCiphertext)
    // ENC-356 slice D: transparently upgrade legacy KDF parameters now
    // that the password has proven correct. Failures keep the legacy
    // material valid and never fail this unlock.
    vaultSession.rewrapVaultIfNeeded(password, saltBase64, wrappedDekBase64)
    return true
}

private suspend fun MainViewModel.finishPasswordUnlock(
    password: String,
    enableBiometric: Boolean,
) {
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
        loggingPort.debug(MainViewModel.TAG, "unlockVault: Biometric opt-in detected, requesting enrollment")
        if (readyAfterReconcile?.pendingVaultReconciliation == null) {
            initializeModelsIfNeeded()
        }
        mutableStartupStateFlow().update {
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
        return
    }

    if (readyAfterReconcile?.pendingVaultReconciliation == null) {
        initializeModelsIfNeeded()
    }

    // Open the main app only after model scan completes so DownloadViewModel receives
    // a populated modelsResult and can auto-start downloads.
    commitVaultUnlocked()
}

private fun MainViewModel.verifyMagicOrFail(verificationCiphertext: String?): Boolean {
    if (vaultSession.verifyMagic(verificationCiphertext)) return true
    loggingPort.error(MainViewModel.TAG, "verifyMagicOrFail: Verification mismatch — DEK does not decrypt magic string")
    vaultSession.clearCachedKey()
    mutableStartupStateFlow().update {
        if (it is AppStartupState.Ready) it.copy(vaultErrorMessage = "Incorrect Vault Password") else it
    }
    return false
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
                    unlockSyncProgress = null,
                    unlockSyncStatus = null,
                ),
            )
        } else {
            it
        }
    }
}

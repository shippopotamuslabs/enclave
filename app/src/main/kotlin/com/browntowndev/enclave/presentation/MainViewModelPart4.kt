package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.browntowndev.enclave.application.port.security.BiometricCipherHandle

/**
 * Biometric-unlock flow split out of [MainViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

/**
 * User declined the clobber. We stay signed in, leave Room intact, and skip cloud sync
 * for this session. The next cold-start unlock will re-detect and re-prompt.
 */
fun MainViewModel.cancelReconciliation() {
    pendingVaultReconciliationPayload = null
    mutableStartupStateFlow().update {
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

internal suspend fun MainViewModel.startCloudListenerIfEligible() {
    val ready = startupState.value as? AppStartupState.Ready ?: return
    if (ready.authState !is VaultAuthUiState.Authenticated) return
    if (ready.pendingVaultReconciliation != null || ready.cloudSyncDeferred) return
    startCloudSyncAndListen(initialUpload = false)
}

/**
 * Persists the currently cached DEK behind the biometric-bound AndroidKeyStore key.
 */
fun MainViewModel.finalizeBiometricEnrollment(cipherHandle: BiometricCipherHandle) {
    vmScope.launch {
        val dek = vaultSession.getCachedDek()
        if (dek == null) {
            DebugLog.e(MainViewModel.TAG, "finalizeBiometricEnrollment: vault is locked, cannot enroll")
            commitVaultUnlocked { it.copy(isBiometricEnrollmentPending = false) }
            return@launch
        }
        val result = storeBiometricDekUseCase(dek, cipherHandle)
        if (!result.isSuccess) {
            DebugLog.e(
                MainViewModel.TAG,
                "finalizeBiometricEnrollment: Failed to store wrapped DEK",
                result.exceptionOrNull(),
            )
        }
        val bioPossibleNow =
            result.isSuccess && vaultSession.isBiometricAvailableWithSecureValue()
        commitVaultUnlocked {
            it.copy(
                isBiometricEnrollmentPending = false,
                isBiometricUnlockPossible = bioPossibleNow || it.isBiometricUnlockPossible,
            )
        }
    }
}

/**
 * Biometric unlock restores the local DEK cache after proving it still decrypts the
 * vault verification anchor (cloud first, then local). Full reconciliation (bootstrap,
 * clobber, initial upload) remains password-only. A stale biometric blob is cleared and
 * the user is asked for their vault password.
 */
fun MainViewModel.unlockWithBiometricCipher(cipherHandle: BiometricCipherHandle) {
    if ((startupState.value as? AppStartupState.Ready)?.isUnlocking == true) return

    vmScope.launch(
        errorHandler.appCoroutineExceptionHandler(
            "vault.unlock.biometric",
            "Failed to unlock vault with biometrics",
            "Failed to unlock",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        setVaultUnlocking()

        try {
            if (!restoreBiometricDek(cipherHandle)) return@launch

            initializeModelsIfNeeded()

            commitVaultUnlocked()

            startCloudListenerIfEligible()
        } finally {
            mutableStartupStateFlow().update {
                if (it is AppStartupState.Ready) it.copy(isUnlocking = false) else it
            }
        }
    }
}

private suspend fun MainViewModel.restoreBiometricDek(cipherHandle: BiometricCipherHandle): Boolean {
    val biometricFailureMessage =
        "Could not unlock with biometrics. Enter your vault password."
    val dek = decryptBiometricDekUseCase(cipherHandle)
    if (dek == null) {
        DebugLog.e(MainViewModel.TAG, "unlockWithBiometricCipher: Failed to unwrap DEK")
        invalidateStaleBiometricUnlock(biometricFailureMessage)
        return false
    }
    val cached = vaultSession.cacheDek(dek)
    if (cached.isFailure) {
        DebugLog.e(
            MainViewModel.TAG,
            "unlockWithBiometricCipher: Failed to cache DEK",
            cached.exceptionOrNull(),
        )
        invalidateStaleBiometricUnlock(biometricFailureMessage)
        return false
    }

    if (!vaultSession.verifyMagic(vaultSession.resolveVerificationPreferCloud(), requireVerification = true)) {
        invalidateStaleBiometricUnlock(biometricFailureMessage)
        return false
    }
    return true
}

internal fun MainViewModel.invalidateStaleBiometricUnlock(failureMessage: String) {
    DebugLog.e(MainViewModel.TAG, "invalidateStaleBiometricUnlock: $failureMessage")
    vaultSession.clearKeyAndBiometricValue()
    mutableStartupStateFlow().update {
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

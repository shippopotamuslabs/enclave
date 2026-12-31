package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase.Companion.VAULT_VERIFICATION_MAGIC_STRING
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.repository.SyncOrchestratorPort
import com.browntowndev.enclave.application.port.repository.SyncProgress
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Vault/session operations behind `MainViewModel` (ENC-24).
 *
 * Owns every repository/port dependency the app-startup ViewModel used to inject directly:
 * DEK cache state, biometric availability, onboarding flag reads, and initial cloud sync.
 * The ViewModel keeps only UI-state orchestration and depends on this interactor plus
 * single-purpose use cases.
 *
 * ENC-1364 (3b-1): password-vault metadata methods are deleted (only callers were the removed
 * startup flows). Verification read and [verifyMagic] stay for the biometric unlock path.
 */
// ENC-943 (TooManyFunctions, 10 functions plus 2 flow properties): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
class VaultSessionInteractor
    @Inject
    constructor(
        private val cryptoManager: CryptoManagerPort,
        private val cloudSyncPort: CloudSyncPort,
        private val vaultMetadataPort: VaultMetadataPort,
        private val biometricPort: BiometricPort,
        private val settingsRepository: SettingsPort,
        private val syncOrchestrator: SyncOrchestratorPort,
    ) {
        fun isVaultLocked(): Boolean = !cryptoManager.hasCachedKey()

        fun isBiometricUnlockPossible(isLocked: Boolean): Boolean =
            isLocked &&
                biometricPort.isBiometricAvailable() &&
                biometricPort.hasSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)

        fun hasBiometricSecureValue(): Boolean = biometricPort.hasSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)

        /** Drops the cached DEK and any biometric-wrapped copy (stale biometric invalidation). */
        fun clearKeyAndBiometricValue() {
            cryptoManager.clearKey()
            biometricPort.clearSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)
        }

        fun stopCloudListening() = cloudSyncPort.stopListening()

        fun cacheDek(dek: ByteArray): Result<Unit> = cryptoManager.cacheDek(dek)

        suspend fun onboardingCompleted(): Boolean =
            settingsRepository
                .settingsFlow
                .first()
                .onboardingCompleted

        val onboardingCompletedFlow: Flow<Boolean>
            get() =
                settingsRepository.settingsFlow
                    .map { it.onboardingCompleted }
                    .distinctUntilChanged()

        val syncProgress: Flow<SyncProgress?>
            get() = syncOrchestrator.syncProgress

        suspend fun startInitialSync(initialUpload: Boolean): Result<Unit> = syncOrchestrator.startInitialSync(initialUpload)

        /** Cloud anchor first so biometric unlock proves the DEK still matches remote vault state. */
        suspend fun resolveVerificationPreferCloud(): String? {
            val verification = cloudSyncPort.getVaultVerificationData().getOrNull()?.takeIf { it.isNotBlank() }
            if (verification != null) {
                vaultMetadataPort.saveVaultVerificationData(verification)
                return verification
            }
            return vaultMetadataPort.getVaultVerificationData()?.takeIf { it.isNotBlank() }
        }

        /**
         * True when the cached DEK decrypts [verificationCiphertext] to the magic string.
         * A missing anchor passes unless [requireVerification] demands one (biometric unlock).
         */
        fun verifyMagic(
            verificationCiphertext: String?,
            requireVerification: Boolean = false,
        ): Boolean {
            if (verificationCiphertext == null) return !requireVerification
            val ciphertextBytes = cryptoManager.decodeBase64(verificationCiphertext)
            // ENC-356 slice D: bound anchors first, legacy null-AAD anchors second.
            val decryptResult =
                cryptoManager.decryptLegacyFallback(ciphertextBytes, VaultAadContexts.vaultVerification)
            return decryptResult.isSuccess && decryptResult.getOrNull() == VAULT_VERIFICATION_MAGIC_STRING
        }
    }

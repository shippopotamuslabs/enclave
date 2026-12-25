package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase.Companion.VAULT_VERIFICATION_MAGIC_STRING
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.repository.SyncOrchestratorPort
import com.browntowndev.enclave.application.port.repository.SyncProgress
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
import com.browntowndev.enclave.application.port.security.encodeSalt
import com.browntowndev.enclave.application.port.security.parseSalt
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Vault/session operations behind `MainViewModel` (ENC-24).
 *
 * Owns every repository/port dependency the app-startup ViewModel used to inject directly:
 * local/cloud vault metadata resolution and persistence, DEK cache state, biometric
 * availability, onboarding flag reads, and initial cloud sync. The ViewModel keeps only
 * UI-state orchestration and depends on this interactor plus single-purpose use cases.
 */
// ENC-943 (TooManyFunctions, 26 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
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

        fun shouldRequestBiometricEnrollment(enableBiometric: Boolean): Boolean =
            enableBiometric &&
                biometricPort.isBiometricAvailable() &&
                !biometricPort.hasSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)

        fun isBiometricAvailableWithSecureValue(): Boolean =
            biometricPort.isBiometricAvailable() &&
                biometricPort.hasSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)

        fun hasBiometricSecureValue(): Boolean = biometricPort.hasSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)

        fun clearCachedKey() = cryptoManager.clearKey()

        /** Drops the cached DEK and any biometric-wrapped copy (stale biometric invalidation). */
        fun clearKeyAndBiometricValue() {
            cryptoManager.clearKey()
            biometricPort.clearSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)
        }

        fun stopCloudListening() = cloudSyncPort.stopListening()

        fun getCachedDek(): ByteArray? = cryptoManager.getCachedDek()

        fun cacheDek(dek: ByteArray): Result<Unit> = cryptoManager.cacheDek(dek)

        fun encodeBase64(data: ByteArray): String = cryptoManager.encodeBase64(data)

        fun decodeBase64(base64: String): ByteArray = cryptoManager.decodeBase64(base64)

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

        /** Local salt first, then cloud (persisting locally), else generate and persist everywhere. */
        suspend fun resolveOrCreateSalt(): Pair<String, ByteArray> {
            var saltBase64 = vaultMetadataPort.getVaultSalt()?.takeIf { it.isNotBlank() }
            if (saltBase64 == null) {
                saltBase64 = cloudSyncPort.getVaultSalt().getOrNull()?.takeIf { it.isNotBlank() }
                if (saltBase64 != null) {
                    vaultMetadataPort.saveVaultSalt(saltBase64)
                }
            }
            if (saltBase64 == null) {
                val newSalt = cryptoManager.generateSalt()
                // ENC-356 slice D: new salts declare the current iteration count in-string.
                saltBase64 =
                    cryptoManager.encodeSalt(newSalt)
                vaultMetadataPort.saveVaultSalt(saltBase64)
                suspendRunCatching { cloudSyncPort.updateVaultSalt(saltBase64) }
            }
            val salt = cryptoManager.parseSalt(saltBase64).salt
            return saltBase64 to salt
        }

        /** Local wrapped DEK first, then cloud (persisting locally). Null means no vault yet. */
        suspend fun resolveWrappedDek(): String? {
            var blob = vaultMetadataPort.getWrappedDek()?.takeIf { it.isNotBlank() }
            if (blob == null) {
                blob = cloudSyncPort.getWrappedDek().getOrNull()?.takeIf { it.isNotBlank() }
                if (blob != null) {
                    vaultMetadataPort.saveWrappedDek(blob)
                }
            }
            return blob
        }

        /** Local verification ciphertext first, then cloud (persisting locally). */
        suspend fun resolveVerification(): String? {
            var verification = vaultMetadataPort.getVaultVerificationData()?.takeIf { it.isNotBlank() }
            if (verification == null) {
                verification = cloudSyncPort.getVaultVerificationData().getOrNull()?.takeIf { it.isNotBlank() }
                if (verification != null) {
                    vaultMetadataPort.saveVaultVerificationData(verification)
                }
            }
            return verification
        }

        /** Cloud anchor first so biometric unlock proves the DEK still matches remote vault state. */
        suspend fun resolveVerificationPreferCloud(): String? {
            val verification = cloudSyncPort.getVaultVerificationData().getOrNull()?.takeIf { it.isNotBlank() }
            if (verification != null) {
                vaultMetadataPort.saveVaultVerificationData(verification)
                return verification
            }
            return vaultMetadataPort.getVaultVerificationData()?.takeIf { it.isNotBlank() }
        }

        /** Persists a freshly wrapped DEK locally and uploads the vault metadata anchor. */
        suspend fun persistWrappedDek(
            wrappedBase64: String,
            salt: String,
        ) {
            vaultMetadataPort.saveWrappedDek(wrappedBase64)
            suspendRunCatching {
                cloudSyncPort.uploadVaultMetadata(
                    VaultMetadata(
                        salt = salt,
                        verification = null,
                        wrappedDek = wrappedBase64,
                    ),
                )
            }
        }

        /**
         * Re-encodes an existing salt string at the current KDF iteration count (same salt
         * bytes), for flows that wrap a fresh DEK under a pre-existing legacy salt.
         */

        /** Iteration count declared by a stored salt string (legacy bare salts: 100k). */
        fun saltIterations(saltBase64: String): Int = cryptoManager.parseSalt(saltBase64).iterations

        fun currentEncodedSalt(saltBase64: String): String {
            val parsed = cryptoManager.parseSalt(saltBase64)
            return cryptoManager.encodeSalt(parsed.salt)
        }

        /**
         * ENC-356 slice D: after a successful password unlock against pre-upgrade parameters,
         * transparently re-wrap the DEK at the current KDF count. Never fails the unlock.
         */
        suspend fun rewrapVaultIfNeeded(
            password: String,
            saltBase64: String,
            wrappedBase64: String,
        ) {
            rewrapVaultIfNeeded(
                cryptoManager = cryptoManager,
                vaultMetadataPort = vaultMetadataPort,
                uploadCloudMetadata = cloudSyncPort::uploadVaultMetadata,
                password = password,
                saltBase64 = saltBase64,
                wrappedBase64 = wrappedBase64,
            )
        }

        /**
         * Encrypts and stores the verification magic string when no anchor exists yet.
         * ENC-356 slice D: new anchors are AAD-bound; a legacy null-AAD anchor that still
         * verifies is rewritten in the bound format (locally and to cloud).
         */
        suspend fun ensureVerificationStored(existing: String?) {
            if (existing != null) {
                if (isLegacyVerification(existing)) {
                    storeVerification()
                }
                return
            }
            storeVerification()
        }

        private fun isLegacyVerification(ciphertextBase64: String): Boolean =
            runCatching {
                val bytes = cryptoManager.decodeBase64(ciphertextBase64)
                val bound =
                    cryptoManager.decrypt(bytes, VaultAadContexts.vaultVerification).getOrNull() ==
                        VAULT_VERIFICATION_MAGIC_STRING
                val legacy =
                    cryptoManager.decrypt(bytes).getOrNull() == VAULT_VERIFICATION_MAGIC_STRING
                legacy && !bound
            }.getOrDefault(false)

        private suspend fun storeVerification() {
            val encryptResult =
                cryptoManager.encrypt(VAULT_VERIFICATION_MAGIC_STRING, VaultAadContexts.vaultVerification)
            encryptResult.onSuccess { ciphertext ->
                val base64Ciphertext = cryptoManager.encodeBase64(ciphertext)
                vaultMetadataPort.saveVaultVerificationData(base64Ciphertext)
                runCatching { cloudSyncPort.updateVaultVerificationData(base64Ciphertext) }
            }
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

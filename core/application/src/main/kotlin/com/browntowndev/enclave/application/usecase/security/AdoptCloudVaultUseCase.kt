package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.CleanupPort
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.domain.model.security.VaultReconciliationOutcome
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

/**
 * Adopts the cloud-side vault as the source of truth on this device. Destructive — wipes all
 * local user data via [CleanupPort.clearAllData], caches the cloud DEK, persists the
 * cloud salt / wrappedDek / verification locally, and clears the AndroidKeyStore-bound DEK
 * alias so a stale biometric blob (wrapping the OLD plaintext DEK) cannot decrypt with the
 * wrong key on the next biometric unlock.
 *
 * Caller MUST surface user confirmation before invoking this use case — the destructive
 * `clearAllData` call cannot be undone.
 */
open class AdoptCloudVaultUseCase
    @Inject
    constructor(
        private val cryptoManager: CryptoManagerPort,
        private val vaultMetadataPort: VaultMetadataPort,
        private val cleanupRepository: CleanupPort,
        private val biometricPort: BiometricPort,
        private val cloudSyncPort: CloudSyncPort,
    ) {
        open suspend operator fun invoke(payload: VaultReconciliationOutcome.MismatchRequiresClobber): Result<Unit> =
            suspendRunCatching {
                cloudSyncPort.stopListeningAndAwait()
                cleanupRepository.clearAllData()
                cryptoManager.cacheDek(payload.cloudDek).getOrThrow()
                vaultMetadataPort.saveVaultSalt(payload.cloudSalt)
                vaultMetadataPort.saveWrappedDek(payload.cloudWrappedDek)
                vaultMetadataPort.saveVaultVerificationData(payload.cloudVerification)
                biometricPort.clearSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)
            }
    }

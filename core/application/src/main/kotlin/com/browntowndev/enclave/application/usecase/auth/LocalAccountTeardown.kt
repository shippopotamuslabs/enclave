package com.browntowndev.enclave.application.usecase.auth

import com.browntowndev.enclave.application.usecase.settings.AutoAssignLocalModelsUseCase
import com.browntowndev.enclave.application.port.repository.CleanupRepository
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases

/**
 * Executes the full local account teardown independently per store so a failure in one
 * never skips clearing the DEK, biometric key, vault metadata, BYOK keys, or Room data.
 */
internal suspend fun clearLocalAccountState(
    cleanupRepository: CleanupRepository,
    cloudSyncPort: CloudSyncPort,
    autoAssignLocalModelsUseCase: AutoAssignLocalModelsUseCase,
    cryptoManager: CryptoManagerPort,
    biometricPort: BiometricPort,
    vaultMetadataPort: VaultMetadataPort,
) {
    runCatching { cryptoManager.clearKey() }
    runCatching { biometricPort.clearSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY) }
    runCatching { vaultMetadataPort.clear() }
    runCatching { cloudSyncPort.stopListeningAndAwait() }
    runCatching { cleanupRepository.clearAllData() }
    runCatching { cloudSyncPort.clearLocalPersistence() }
    runCatching { autoAssignLocalModelsUseCase() }
}

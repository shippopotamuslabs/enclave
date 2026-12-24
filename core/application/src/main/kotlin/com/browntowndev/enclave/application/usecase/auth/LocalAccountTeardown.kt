package com.browntowndev.enclave.application.usecase.auth

import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.settings.AutoAssignLocalModelsUseCase
import com.browntowndev.enclave.application.port.repository.CleanupPort
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import com.browntowndev.enclave.domain.util.suspendRunCatching

/**
 * Executes the full local account teardown independently per store so a failure in one
 * never skips clearing the DEK, biometric key, vault metadata, BYOK keys, or Room data.
 */
// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun clearLocalAccountState(
    cleanupRepository: CleanupPort,
    cloudSyncPort: CloudSyncPort,
    autoAssignLocalModelsUseCase: AutoAssignLocalModelsUseCase,
    cryptoManager: CryptoManagerPort,
    biometricPort: BiometricPort,
    vaultMetadataPort: VaultMetadataPort,
    enabledModelsGuard: EnabledModelsGuard,
    liveCatalogPort: LiveProvidedCatalogPort,
    byokEnabledModelsGuard: ByokEnabledModelsGuard,
    localEnabledModelsGuard: LocalEnabledModelsGuard,
) {
    suspendRunCatching { cryptoManager.clearKey() }
    suspendRunCatching { biometricPort.clearSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY) }
    suspendRunCatching { vaultMetadataPort.clear() }
    suspendRunCatching { cloudSyncPort.stopListeningAndAwait() }
    suspendRunCatching { cleanupRepository.clearAllData() }
    suspendRunCatching { enabledModelsGuard.withLock { clear() } }
    suspendRunCatching { byokEnabledModelsGuard.withLock { clear() } }
    suspendRunCatching { localEnabledModelsGuard.withLock { clear() } }
    suspendRunCatching { liveCatalogPort.clear() }
    suspendRunCatching { cloudSyncPort.clearLocalPersistence() }
    suspendRunCatching { autoAssignLocalModelsUseCase() }
}

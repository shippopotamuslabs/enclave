package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.auth.clearLocalAccountState
import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.repository.CleanupPort
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import javax.inject.Inject

/**
 * Deletes the remote account (cloud data, storage, auth user), signs out locally,
 * and wipes all local vault keys, Room tables, BYOK keys, and media files.
 *
 * Cloud deletion failures short-circuit so local state and auth remain untouched on error.
 * Once cloud deletion succeeds, local teardown runs even if local [AuthManagerPort.signOut] returns failure.
 */
open class DeleteAccountUseCase
    // ENC-943 (LongParameterList, 11 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val cloudSyncPort: CloudSyncPort,
        private val authManager: AuthManagerPort,
        private val cleanupRepository: CleanupPort,
        private val cryptoManager: CryptoManagerPort,
        private val biometricPort: BiometricPort,
        private val vaultMetadataPort: VaultMetadataPort,
        private val autoAssignLocalModelsUseCase: AutoAssignLocalModelsUseCase,
        private val enabledModelsGuard: EnabledModelsGuard,
        private val liveCatalogPort: LiveProvidedCatalogPort,
        private val byokEnabledModelsGuard: ByokEnabledModelsGuard,
        private val localEnabledModelsGuard: LocalEnabledModelsGuard,
    ) {
        open suspend operator fun invoke(): Result<Unit> =
            cloudSyncPort.deleteUserAccount().fold(
                onSuccess = {
                    val signOutResult = runCatching { authManager.signOut() }.getOrElse { Result.failure(it) }
                    clearLocalAccountState(
                        cleanupRepository = cleanupRepository,
                        cloudSyncPort = cloudSyncPort,
                        autoAssignLocalModelsUseCase = autoAssignLocalModelsUseCase,
                        cryptoManager = cryptoManager,
                        biometricPort = biometricPort,
                        vaultMetadataPort = vaultMetadataPort,
                        enabledModelsGuard = enabledModelsGuard,
                        liveCatalogPort = liveCatalogPort,
                        byokEnabledModelsGuard = byokEnabledModelsGuard,
                        localEnabledModelsGuard = localEnabledModelsGuard,
                    )
                    signOutResult
                },
                onFailure = { Result.failure(it) },
            )
    }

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
import javax.inject.Inject

/**
 * Deletes the remote account (cloud data, storage, auth user), signs out locally,
 * and wipes all local vault keys, Room tables, BYOK keys, and media files.
 *
 * Cloud deletion failures short-circuit so local state and auth remain untouched on error.
 * Once cloud deletion succeeds, local teardown runs even if local [AuthManagerPort.signOut] returns failure.
 */
open class DeleteAccountUseCase
    // ENC-1432 (LongParameterList): Hilt DI constructor: each parameter is a distinct injected port/use-case
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val cloudSyncPort: CloudSyncPort,
        private val authManager: AuthManagerPort,
        private val cleanupRepository: CleanupPort,
        private val biometricPort: BiometricPort,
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
                        biometricPort = biometricPort,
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

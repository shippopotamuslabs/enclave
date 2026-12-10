package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.auth.clearLocalAccountState
import com.browntowndev.enclave.application.port.auth.AuthManager
import com.browntowndev.enclave.application.port.repository.CleanupRepository
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import javax.inject.Inject

/**
 * Deletes the remote account (cloud data, storage, auth user), signs out locally,
 * and wipes all local vault keys, Room tables, BYOK keys, and media files.
 *
 * Cloud deletion failures short-circuit so local state and auth remain untouched on error.
 * Once cloud deletion succeeds, local teardown runs even if local [AuthManager.signOut] returns failure.
 */
open class DeleteAccountUseCase
    @Inject
    constructor(
        private val cloudSyncPort: CloudSyncPort,
        private val authManager: AuthManager,
        private val cleanupRepository: CleanupRepository,
        private val cryptoManager: CryptoManagerPort,
        private val biometricPort: BiometricPort,
        private val vaultMetadataPort: VaultMetadataPort,
        private val autoAssignLocalModelsUseCase: AutoAssignLocalModelsUseCase,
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
                    )
                    signOutResult
                },
                onFailure = { Result.failure(it) },
            )
    }

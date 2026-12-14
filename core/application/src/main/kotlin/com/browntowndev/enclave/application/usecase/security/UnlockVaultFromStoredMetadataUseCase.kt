package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.application.port.security.parseSalt
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

/**
 * Unlocks the vault using locally persisted metadata when available; otherwise fetches cloud
 * vault metadata, persists it locally, and unlocks. Shared by Settings re-auth and any flow that
 * must cache the DEK after reconciliation without duplicating cloud-vs-local branching.
 *
 * ENC-356 slice D: salt strings carry their PBKDF2 iteration count (`v2:<n>:<base64>`;
 * bare legacy salts parse at 100k). After a successful unlock against pre-upgrade
 * parameters the DEK is transparently re-wrapped at the current count and the new material
 * persisted, so the next unlock uses the stronger derivation. Wrong passwords persist
 * nothing.
 */
open class UnlockVaultFromStoredMetadataUseCase
    @Inject
    constructor(
        private val unlockVaultUseCase: UnlockVaultUseCase,
        private val cryptoManager: CryptoManagerPort,
        private val vaultMetadataPort: VaultMetadataPort,
        private val cloudSyncPort: CloudSyncPort,
    ) {
        open suspend operator fun invoke(password: String): Result<Unit> {
            val localSaltBase64 = vaultMetadataPort.getVaultSalt()?.takeIf { it.isNotBlank() }
            val localWrappedBase64 = vaultMetadataPort.getWrappedDek()?.takeIf { it.isNotBlank() }
            return if (localSaltBase64 != null && localWrappedBase64 != null) {
                val parsed = cryptoManager.parseSalt(localSaltBase64)
                val result =
                    unlockVaultUseCase(
                        password = password,
                        salt = parsed.salt,
                        wrappedDek = cryptoManager.decodeBase64(localWrappedBase64),
                        kdfIterations = parsed.iterations,
                    )
                if (result.isSuccess) {
                    rewrapVaultIfNeeded(
                        cryptoManager = cryptoManager,
                        vaultMetadataPort = vaultMetadataPort,
                        uploadCloudMetadata = cloudSyncPort::uploadVaultMetadata,
                        password = password,
                        saltBase64 = localSaltBase64,
                        wrappedBase64 = localWrappedBase64,
                    )
                }
                result
            } else {
                unlockFromCloudMetadata(password)
            }
        }

        private suspend fun unlockFromCloudMetadata(password: String): Result<Unit> {
            val cloudMetadata =
                suspendRunCatching { cloudSyncPort.fetchVaultMetadata().getOrThrow() }
                    .getOrElse { return Result.failure(it) }
                    ?: return Result.failure(IllegalStateException("Cloud vault metadata missing"))
            val cloudSaltBase64 =
                cloudMetadata.salt.takeIf { it.isNotBlank() }
                    ?: return Result.failure(IllegalStateException("Cloud vault salt missing"))
            val cloudWrappedBase64 =
                cloudMetadata.wrappedDek?.takeIf { it.isNotBlank() }
                    ?: return Result.failure(IllegalStateException("Cloud wrapped DEK missing"))

            return suspendRunCatching {
                val parsed = cryptoManager.parseSalt(cloudSaltBase64)
                unlockVaultUseCase(
                    password = password,
                    salt = parsed.salt,
                    wrappedDek = cryptoManager.decodeBase64(cloudWrappedBase64),
                    kdfIterations = parsed.iterations,
                ).getOrThrow()

                vaultMetadataPort.saveVaultSalt(cloudSaltBase64)
                vaultMetadataPort.saveWrappedDek(cloudWrappedBase64)
                cloudMetadata.verification?.takeIf { it.isNotBlank() }?.let {
                    vaultMetadataPort.saveVaultVerificationData(it)
                }
                rewrapVaultIfNeeded(
                    cryptoManager = cryptoManager,
                    vaultMetadataPort = vaultMetadataPort,
                    uploadCloudMetadata = cloudSyncPort::uploadVaultMetadata,
                    password = password,
                    saltBase64 = cloudSaltBase64,
                    wrappedBase64 = cloudWrappedBase64,
                )
            }
        }
    }

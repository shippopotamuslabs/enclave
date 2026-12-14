package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

/**
 * Pushes the locally-cached salt + wrappedDek (+ optional verification) to Firestore on the
 * first sign-in from a device whose user document has no vault material yet. Non-destructive
 * and safe to run silently — there is no other-device data at risk.
 *
 * Returns failure if the local store is missing salt or wrappedDek (the device cannot bootstrap
 * a vault it never had).
 */
open class BootstrapCloudVaultFromLocalUseCase
    @Inject
    constructor(
        private val vaultMetadataPort: VaultMetadataPort,
        private val cloudSyncPort: CloudSyncPort,
    ) {
        open suspend operator fun invoke(): Result<Unit> {
            val salt =
                readRequiredField(
                    read = { vaultMetadataPort.getVaultSalt() },
                    missingMessage = "Cannot bootstrap cloud vault: local salt is missing",
                ).getOrElse { return Result.failure(it) }
            val wrappedDek =
                readRequiredField(
                    read = { vaultMetadataPort.getWrappedDek() },
                    missingMessage = "Cannot bootstrap cloud vault: local wrappedDek is missing",
                ).getOrElse { return Result.failure(it) }
            val verification =
                suspendRunCatching { vaultMetadataPort.getVaultVerificationData() }
                    .getOrElse { return Result.failure(it) }

            return suspendRunCatching {
                cloudSyncPort
                    .uploadVaultMetadata(
                        VaultMetadata(
                            salt = salt,
                            verification = verification,
                            wrappedDek = wrappedDek,
                        ),
                    ).getOrThrow()
            }
        }

        private suspend fun readRequiredField(
            read: suspend () -> String?,
            missingMessage: String,
        ): Result<String> {
            val value =
                suspendRunCatching { read() }
                    .getOrElse { return Result.failure(it) }
                    ?.takeIf { it.isNotBlank() }
                    ?: return Result.failure(IllegalStateException(missingMessage))
            return Result.success(value)
        }
    }

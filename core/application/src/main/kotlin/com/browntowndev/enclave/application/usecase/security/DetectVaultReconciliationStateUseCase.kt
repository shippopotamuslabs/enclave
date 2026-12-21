package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.application.port.security.parseSalt
import com.browntowndev.enclave.application.port.security.unwrapDekWithFallback
import com.browntowndev.enclave.domain.model.security.VaultReconciliationOutcome
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

/**
 * Read-only classification of the local-vs-cloud vault state. Never mutates anything — does
 * not cache DEKs, does not write to local storage, does not call cloud writes. Pure analysis.
 *
 * The caller is expected to act on the returned [VaultReconciliationOutcome]:
 *  - [VaultReconciliationOutcome.AlreadyMatching] / [VaultReconciliationOutcome.NoLocalVault]
 *    → start cloud sync immediately.
 *  - [VaultReconciliationOutcome.NoCloudVault] → run [BootstrapCloudVaultFromLocalUseCase].
 *  - [VaultReconciliationOutcome.PasswordMismatch] → surface "Incorrect Vault Password".
 *  - [VaultReconciliationOutcome.MismatchRequiresClobber] → MUST surface user confirmation
 *    before invoking [AdoptCloudVaultUseCase] (destructive).
 */
open class DetectVaultReconciliationStateUseCase
    @Inject
    constructor(
        private val cryptoManager: CryptoManagerPort,
        private val vaultMetadataPort: VaultMetadataPort,
        private val cloudSyncPort: CloudSyncPort,
    ) {
        @Suppress("ReturnCount")
        open suspend operator fun invoke(password: String): Result<VaultReconciliationOutcome> =
            suspendRunCatching {
                val cloudMetadata =
                    cloudSyncPort.fetchVaultMetadata().getOrNull()
                        ?: return@suspendRunCatching VaultReconciliationOutcome.NoCloudVault
                val cloudSalt =
                    cloudMetadata.salt.takeIf { it.isNotBlank() }
                        ?: return@suspendRunCatching VaultReconciliationOutcome.NoCloudVault
                val cloudWrapped =
                    cloudMetadata.wrappedDek
                        ?.takeIf { it.isNotBlank() }
                        ?: return@suspendRunCatching VaultReconciliationOutcome.NoCloudVault

                val localWrappedBase64 =
                    vaultMetadataPort.getWrappedDek()?.takeIf { it.isNotBlank() }
                        ?: return@suspendRunCatching VaultReconciliationOutcome.NoLocalVault
                val localSaltBase64 =
                    vaultMetadataPort.getVaultSalt()?.takeIf { it.isNotBlank() }
                        ?: return@suspendRunCatching VaultReconciliationOutcome.NoLocalVault

                if (localWrappedBase64 == cloudWrapped && localSaltBase64 == cloudSalt) {
                    return@suspendRunCatching VaultReconciliationOutcome.AlreadyMatching
                }

                // ENC-356 slice D: each side derives with its own stored iteration count
                // (legacy bare salts parse at 100k), with cross-generation fallback so a
                // locally rewrapped vault still reconciles against a not-yet-rewrapped cloud
                // copy (same salt bytes, same DEK, different declared counts).
                val parsedCloudSalt = cryptoManager.parseSalt(cloudSalt)
                val cloudWrappedBytes = cryptoManager.decodeBase64(cloudWrapped)
                val cloudDek =
                    cryptoManager
                        .unwrapDekWithFallback(password, parsedCloudSalt.salt, parsedCloudSalt.iterations, cloudWrappedBytes)
                        .getOrNull()
                        ?.first
                        ?: return@suspendRunCatching VaultReconciliationOutcome.PasswordMismatch

                val parsedLocalSalt = cryptoManager.parseSalt(localSaltBase64)
                val localWrappedBytes = cryptoManager.decodeBase64(localWrappedBase64)
                val localDek =
                    cryptoManager
                        .unwrapDekWithFallback(password, parsedLocalSalt.salt, parsedLocalSalt.iterations, localWrappedBytes)
                        .getOrNull()
                        ?.first

                if (localDek != null && localDek.contentEquals(cloudDek)) {
                    return@suspendRunCatching VaultReconciliationOutcome.AlreadyMatching
                }

                VaultReconciliationOutcome.MismatchRequiresClobber(
                    cloudDek = cloudDek,
                    cloudSalt = cloudMetadata.salt,
                    cloudWrappedDek = cloudWrapped,
                    cloudVerification = cloudMetadata.verification,
                )
            }
    }

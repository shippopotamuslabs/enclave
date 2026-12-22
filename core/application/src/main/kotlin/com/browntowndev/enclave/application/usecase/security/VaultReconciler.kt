package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.application.port.security.encodeSalt
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase.Companion.VAULT_VERIFICATION_MAGIC_STRING
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

/**
 * Single owner of vault reconciliation sequencing (ENC-1023): clear the cached DEK, stop
 * cloud listening, classify local-vs-cloud vault state with
 * [DetectVaultReconciliationStateUseCase], then — and only then — start cloud sync and its
 * listener, or stop at a typed outcome for the caller to map to UI state.
 *
 * Two entry preconditions exist and are explicit at the call site:
 * - `dekAlreadyCached = true` (cold-start password unlock): the caller has already proven
 *   the password against the local wrapped DEK, so no second unlock runs. A `NoCloudVault`
 *   bootstrap failure is reported on [VaultReconcileResult.SyncStarted] and sync still
 *   starts, matching the cold-start contract.
 * - `dekAlreadyCached = false` (settings re-auth): [prepareForReauth] cleared the DEK and
 *   stopped listening before the password prompt, so reconciliation unlocks from stored
 *   metadata after detection, and `NoCloudVault` branches on local material (bootstrap an
 *   existing vault, create the first vault, or [VaultReconcileResult.VaultNotInitialized]).
 *
 * Reactive triggers (auth-state collection, uid-change decisions, lock flips) stay with
 * callers; this class owns only the effect ordering after a trigger fires.
 */
// ENC-943 (LongParameterList, 9 params): Cohesive sequencing boundary over the vault use cases it composes; grouping rejected: the injected graph stays visible at the provision site.
@Suppress("LongParameterList")
open class VaultReconciler
    @Inject
    constructor(
        private val cryptoManager: CryptoManagerPort,
        private val cloudSyncPort: CloudSyncPort,
        private val vaultMetadataPort: VaultMetadataPort,
        private val detectVaultReconciliationStateUseCase: DetectVaultReconciliationStateUseCase,
        private val bootstrapCloudVaultFromLocalUseCase: BootstrapCloudVaultFromLocalUseCase,
        private val unlockVaultFromStoredMetadataUseCase: UnlockVaultFromStoredMetadataUseCase,
        private val createVaultUseCase: CreateVaultUseCase,
        private val adoptCloudVaultUseCase: AdoptCloudVaultUseCase,
        private val startInitialSyncUseCase: StartInitialSyncUseCase,
    ) {
        /** Drops the cached DEK, then stops cloud listening. Safe to call before any re-auth prompt. */
        open fun prepareForReauth() {
            cryptoManager.clearKey()
            cloudSyncPort.stopListening()
        }

        open suspend fun reconcile(
            password: String,
            dekAlreadyCached: Boolean,
        ): VaultReconcileResult {
            val outcome =
                detectVaultReconciliationStateUseCase(password).getOrElse {
                    return VaultReconcileResult.DetectorFailed(it)
                }
            return when (outcome) {
                is VaultReconciliationOutcome.AlreadyMatching,
                is VaultReconciliationOutcome.NoLocalVault,
                -> {
                    if (dekAlreadyCached) {
                        startSync(uploadLocalFirst = true)
                    } else {
                        unlockThenStartSync(password, uploadLocalFirst = true)
                    }
                }
                is VaultReconciliationOutcome.NoCloudVault -> {
                    if (dekAlreadyCached) {
                        bootstrapThenStartSync()
                    } else {
                        reconcileNoCloudVault(password)
                    }
                }
                is VaultReconciliationOutcome.PasswordMismatch -> VaultReconcileResult.PasswordMismatch
                is VaultReconciliationOutcome.MismatchRequiresClobber ->
                    VaultReconcileResult.RequiresClobber(outcome)
            }
        }

        /** Runs the confirmed clobber, then starts sync without uploading local data. */
        open suspend fun confirmAdoption(
            payload: VaultReconciliationOutcome.MismatchRequiresClobber,
        ): VaultReconcileResult {
            adoptCloudVaultUseCase(payload).getOrElse { return VaultReconcileResult.AdoptFailed(it) }
            return startSync(uploadLocalFirst = false)
        }

        /** Starts initial cloud sync through the entitlement-gated use case. */
        open suspend fun startSync(uploadLocalFirst: Boolean): VaultReconcileResult =
            when (val result = startInitialSyncUseCase(uploadLocalFirst)) {
                is StartCloudSyncResult.Started -> VaultReconcileResult.SyncStarted()
                is StartCloudSyncResult.SubscriptionRequired -> VaultReconcileResult.SyncSubscriptionRequired
                is StartCloudSyncResult.Failed -> VaultReconcileResult.SyncFailed(result.cause)
            }

        open suspend fun retrySyncAndIndexing() {
            startInitialSyncUseCase.retrySyncAndIndexing()
        }

        private suspend fun unlockThenStartSync(
            password: String,
            uploadLocalFirst: Boolean,
        ): VaultReconcileResult {
            unlockVaultFromStoredMetadataUseCase(password).getOrElse {
                return VaultReconcileResult.UnlockFailed
            }
            return startSync(uploadLocalFirst = uploadLocalFirst)
        }

        private suspend fun bootstrapThenStartSync(): VaultReconcileResult {
            val bootstrapCause = bootstrapCloudVaultFromLocalUseCase().exceptionOrNull()
            val started = startSync(uploadLocalFirst = true)
            return if (started is VaultReconcileResult.SyncStarted) {
                VaultReconcileResult.SyncStarted(bootstrapCause = bootstrapCause)
            } else {
                started
            }
        }

        private suspend fun reconcileNoCloudVault(password: String): VaultReconcileResult {
            val salt = vaultMetadataPort.getVaultSalt()?.takeIf { it.isNotBlank() }
            val wrappedDek = vaultMetadataPort.getWrappedDek()?.takeIf { it.isNotBlank() }
            return when {
                salt != null && wrappedDek != null -> bootstrapExistingVault(password)
                salt == null && wrappedDek == null -> {
                    createVaultFromScratch(password).getOrElse {
                        return VaultReconcileResult.CreateVaultFailed(it)
                    }
                    startSync(uploadLocalFirst = false)
                }
                else -> VaultReconcileResult.VaultNotInitialized
            }
        }

        private suspend fun bootstrapExistingVault(password: String): VaultReconcileResult {
            bootstrapCloudVaultFromLocalUseCase().getOrElse {
                return VaultReconcileResult.BootstrapFailed(it)
            }
            return unlockThenStartSync(password, uploadLocalFirst = true)
        }

        private suspend fun createVaultFromScratch(password: String): Result<Unit> =
            suspendRunCatching {
                val salt = cryptoManager.generateSalt()
                val saltBase64 = cryptoManager.encodeSalt(salt)
                val wrappedDek = createVaultUseCase(password, salt).getOrThrow()
                val wrappedDekBase64 = cryptoManager.encodeBase64(wrappedDek)

                vaultMetadataPort.saveVaultSalt(saltBase64)
                vaultMetadataPort.saveWrappedDek(wrappedDekBase64)

                val verificationBase64 = ensureVerificationStored()
                runCatching {
                    cloudSyncPort.uploadVaultMetadata(
                        VaultMetadata(
                            salt = saltBase64,
                            verification = verificationBase64,
                            wrappedDek = wrappedDekBase64,
                        ),
                    )
                }
                Unit
            }

        private suspend fun ensureVerificationStored(): String? {
            val existing = vaultMetadataPort.getVaultVerificationData()?.takeIf { it.isNotBlank() }
            if (existing != null) return existing

            val encryptResult =
                cryptoManager.encrypt(VAULT_VERIFICATION_MAGIC_STRING, VaultAadContexts.vaultVerification)
            return encryptResult.getOrNull()?.let { ciphertext ->
                val base64Ciphertext = cryptoManager.encodeBase64(ciphertext)
                vaultMetadataPort.saveVaultVerificationData(base64Ciphertext)
                base64Ciphertext
            }
        }
    }

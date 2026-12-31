package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.CleanupPort
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

/**
 * Single owner of vault sync sequencing after ENC-1372: clear the cached DEK, stop
 * cloud listening, start cloud sync and its listener, or — after explicit user
 * confirmation of an account switch — wipe local data, then start sync without
 * uploading local data. The detector-based reconciliation family was deleted;
 * there is no cloud metadata read and no password unlock on this path.
 *
 * Reactive triggers (auth-state collection, uid-change decisions, lock flips) stay with
 * callers; this class owns only the effect ordering after a trigger fires.
 */
open class VaultReconciler
    @Inject
    constructor(
        internal val cryptoManager: CryptoManagerPort,
        internal val cloudSyncPort: CloudSyncPort,
        private val cleanupPort: CleanupPort,
        private val biometricPort: BiometricPort,
        private val startInitialSyncUseCase: StartInitialSyncUseCase,
    ) {
        /**
         * Drops the cached DEK, stops cloud listening, and cancels enqueued and
         * running sync work so a queued worker cannot upload the previous
         * account's local data into the new account (ENC-1372). Safe to call
         * before any re-auth prompt.
         */
        open fun prepareForReauth() {
            cryptoManager.clearKey()
            cloudSyncPort.stopListening()
            startInitialSyncUseCase.cancelSyncWork()
        }

        /**
         * Runs the confirmed account-switch wipe, then starts sync without uploading local data.
         * Wipe scope mirrors the deleted cloud adoption minus the cloud adopt: stop listening
         * and await it, clear all local data, clear the biometric DEK alias. Callers must
         * surface user confirmation (destructive) before invoking this.
         */
        open suspend fun confirmAccountSwitchWipe(): VaultReconcileResult {
            // Stopping the listener is the only non-destructive step: a failure here
            // leaves local data intact and cancellation stays safe.
            suspendRunCatching { cloudSyncPort.stopListeningAndAwait() }
                .getOrElse { return VaultReconcileResult.WipeFailedBeforeDestructive(it) }
            // From here the wipe is destructive: a failure means local data may
            // already be gone, and callers must not promise otherwise on cancel.
            suspendRunCatching { cleanupPort.clearAllData() }
                .getOrElse { return VaultReconcileResult.WipeFailedAfterDestructiveStart(it) }
            // Best-effort only: a biometric alias clear failure never fails the wipe.
            suspendRunCatching {
                biometricPort.clearSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)
            }
            return startSync(uploadLocalFirst = false)
        }

        /** Starts initial cloud sync through the entitlement-gated use case. */
        open suspend fun startSync(uploadLocalFirst: Boolean): VaultReconcileResult =
            when (val result = startInitialSyncUseCase(uploadLocalFirst)) {
                is StartCloudSyncResult.Started -> VaultReconcileResult.SyncStarted
                is StartCloudSyncResult.SubscriptionRequired -> VaultReconcileResult.SyncSubscriptionRequired
                is StartCloudSyncResult.Failed -> VaultReconcileResult.SyncFailed(result.cause)
            }

        open suspend fun retrySyncAndIndexing() {
            startInitialSyncUseCase.retrySyncAndIndexing()
        }
    }

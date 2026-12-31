package com.browntowndev.enclave.application.usecase.security

/**
 * Outcome of [VaultReconciler] sequencing, returned for caller state mapping only.
 * Sync (and its listener) starts inside the reconciler before [SyncStarted] /
 * [SyncSubscriptionRequired] returns, and never happens for [SyncFailed] or a
 * wipe failure (ENC-1372: the detector-based variants were deleted with the
 * reconciler family).
 */
sealed interface VaultReconcileResult {
    /** Cloud sync (and its listener) started. */
    data object SyncStarted : VaultReconcileResult

    /** Entitlement gate stopped sync cleanly; no upload, replay, or listener started. */
    data object SyncSubscriptionRequired : VaultReconcileResult

    data class SyncFailed(
        val cause: Throwable?,
    ) : VaultReconcileResult

    /**
     * The confirmed account-switch wipe failed before any destructive step ran
     * (stopping cloud listening failed). Local data is still intact, so the
     * user can safely cancel out of the confirmation.
     */
    data class WipeFailedBeforeDestructive(
        val cause: Throwable?,
    ) : VaultReconcileResult

    /**
     * The confirmed account-switch wipe failed after or during the destructive
     * clear started. Local data may already be gone, so cancelling must not
     * promise that the data survives.
     */
    data class WipeFailedAfterDestructiveStart(
        val cause: Throwable?,
    ) : VaultReconcileResult
}

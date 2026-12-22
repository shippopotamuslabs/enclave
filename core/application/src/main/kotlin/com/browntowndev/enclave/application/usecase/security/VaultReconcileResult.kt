package com.browntowndev.enclave.application.usecase.security

/**
 * Outcome of [VaultReconciler] sequencing, returned for caller state mapping only.
 * Callers own no sequencing: sync/listener start happens inside the reconciler before
 * [SyncStarted]/[SyncSubscriptionRequired] is returned, and never happens for
 * [PasswordMismatch], [RequiresClobber], [DetectorFailed], [UnlockFailed],
 * [BootstrapFailed], [CreateVaultFailed], [VaultNotInitialized], or [AdoptFailed].
 */
sealed interface VaultReconcileResult {
    /**
     * Cloud sync (and its listener) started. [bootstrapCause] is non-null only on the
     * already-unlocked `NoCloudVault` path when the best-effort cloud bootstrap failed;
     * from that path it is carried on [SyncStarted], [SyncSubscriptionRequired], and
     * [SyncFailed] alike so callers may log it unconditionally. It is always null on
     * re-auth paths, where bootstrap failure returns [BootstrapFailed] instead.
     */
    data class SyncStarted(
        val bootstrapCause: Throwable? = null,
    ) : VaultReconcileResult

    /** Entitlement gate stopped sync cleanly; no upload, replay, or listener started. */
    data class SyncSubscriptionRequired(
        val bootstrapCause: Throwable? = null,
    ) : VaultReconcileResult

    data class SyncFailed(
        val cause: Throwable?,
        val bootstrapCause: Throwable? = null,
    ) : VaultReconcileResult

    data class DetectorFailed(
        val cause: Throwable?,
    ) : VaultReconcileResult

    data object PasswordMismatch : VaultReconcileResult

    data class RequiresClobber(
        val payload: VaultReconciliationOutcome.MismatchRequiresClobber,
    ) : VaultReconcileResult

    /** Re-auth only: unlocking from stored metadata failed after detection succeeded. */
    data object UnlockFailed : VaultReconcileResult

    data class BootstrapFailed(
        val cause: Throwable?,
    ) : VaultReconcileResult

    data class CreateVaultFailed(
        val cause: Throwable?,
    ) : VaultReconcileResult

    /** Re-auth only: exactly one of local salt / wrapped DEK exists, so no vault can be used. */
    data object VaultNotInitialized : VaultReconcileResult

    data class AdoptFailed(
        val cause: Throwable?,
    ) : VaultReconcileResult
}

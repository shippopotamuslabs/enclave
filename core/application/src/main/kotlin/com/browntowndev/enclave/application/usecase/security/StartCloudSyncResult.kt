package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.domain.model.entitlement.EntitlementState

/**
 * Outcome of [StartCloudSyncListeningUseCase]. Only [Started] begins the live listener;
 * [SubscriptionRequired] stops cleanly without retry churn, and [Failed] preserves the
 * previous retryable-error behavior for transient failures.
 */
sealed interface StartCloudSyncResult {
    data object Started : StartCloudSyncResult

    data object SubscriptionRequired : StartCloudSyncResult

    data class Failed(
        val cause: Throwable,
    ) : StartCloudSyncResult
}

internal fun EntitlementState.cloudSyncGateFailureOrNull(): StartCloudSyncResult? =
    when (this) {
        is EntitlementState.NotEntitled -> StartCloudSyncResult.SubscriptionRequired
        is EntitlementState.Checking -> StartCloudSyncResult.Failed(IllegalStateException("Entitlement check in progress"))
        is EntitlementState.Error -> StartCloudSyncResult.Failed(IllegalStateException("Entitlement check failed"))
        is EntitlementState.SignedOut -> StartCloudSyncResult.Failed(IllegalStateException("Signed out"))
        is EntitlementState.Entitled -> null
    }

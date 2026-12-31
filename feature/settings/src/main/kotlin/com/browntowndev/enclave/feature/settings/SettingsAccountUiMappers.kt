package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.sync.SyncIndexingPhase
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus

internal fun AuthState.toUi(): AuthStateUi =
    when (this) {
        is AuthState.Authenticated -> AuthStateUi.Authenticated(user.toUi())
        AuthState.Loading -> AuthStateUi.Loading
        AuthState.Unauthenticated -> AuthStateUi.Unauthenticated
        is AuthState.Error -> AuthStateUi.Error(message)
    }

internal fun EntitlementState.toSubscriptionUiState(): SubscriptionUiState =
    when (this) {
        is EntitlementState.Entitled ->
            SubscriptionUiState.Subscribed(
                expiryLabel = expiryTimeMillis?.let { formatSubscriptionExpiry(it) },
            )
        EntitlementState.NotEntitled -> SubscriptionUiState.NotSubscribed
        EntitlementState.Error -> SubscriptionUiState.Error
        EntitlementState.Checking,
        EntitlementState.SignedOut,
        -> SubscriptionUiState.Hidden
    }

internal fun UserProfile.toUi(): UserProfileUi =
    UserProfileUi(
        uid = uid,
        displayName = displayName,
        email = email,
        photoUrl = photoUrl,
    )

/** Formats domain sync/indexing status into display copy; the domain model carries no presentation strings. */
internal fun SyncIndexingStatus.toUi(): SyncIndexingStatusUi =
    when (this) {
        SyncIndexingStatus.Idle -> SyncIndexingStatusUi.Idle
        is SyncIndexingStatus.Running ->
            SyncIndexingStatusUi.Running(
                label =
                    when (phase) {
                        SyncIndexingPhase.CLOUD_SYNC ->
                            if (totalCount != null) {
                                "Syncing updates ($appliedCount/$totalCount)..."
                            } else {
                                "Syncing updates..."
                            }
                        SyncIndexingPhase.EMBEDDING_INDEXING ->
                            if (totalCount != null) {
                                "Indexing data ($appliedCount/$totalCount)..."
                            } else {
                                "Indexing models and data..."
                            }
                    },
                progressFraction = progressFraction,
            )
        is SyncIndexingStatus.Failed ->
            // Map by typed phase only: the domain reason carries raw worker
            // exception text (e.g. SQLite constraint messages), which must
            // never reach the account card (ENC-1088). The raw cause stays in
            // logs/telemetry upstream.
            SyncIndexingStatusUi.Failed(
                when (phase) {
                    SyncIndexingPhase.CLOUD_SYNC -> "Cloud sync failed"
                    SyncIndexingPhase.EMBEDDING_INDEXING -> "Data indexing failed"
                },
            )
    }

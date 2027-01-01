package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.GoogleSignInButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

// ENC-1438 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun AccountSection(
    authState: AuthStateUi,
    accountPresence: AccountPresenceUi = AccountPresenceUi.NO_ACCOUNT,
    subscription: SubscriptionUiState = SubscriptionUiState.Hidden,
    syncIndexingStatus: SyncIndexingStatusUi = SyncIndexingStatusUi.Idle,
    showSyncRetry: Boolean = false,
    isGoogleSignInInFlight: Boolean = false,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
    onRetrySyncClick: () -> Unit = {},
    onOpenSubscription: () -> Unit = {},
) {
    EnclaveSectionHeader(text = "Account")
    EnclaveSettingsSection {
        if (accountPresence == AccountPresenceUi.NO_ACCOUNT) {
            GoogleSignInButton(onClick = onLoginClick, enabled = !isGoogleSignInInFlight)
            return@EnclaveSettingsSection
        }
        SubscriptionRow(
            subscription = subscription,
            onOpenSubscription = onOpenSubscription,
        )
        when (authState) {
            is AuthStateUi.Authenticated ->
                AuthenticatedAccountPanel(
                    authState = authState,
                    syncIndexingStatus = syncIndexingStatus,
                    showSyncRetry = showSyncRetry,
                    onLogoutClick = onLogoutClick,
                    onRetrySyncClick = onRetrySyncClick,
                )
            AuthStateUi.Unauthenticated -> {
                GoogleSignInButton(onClick = onLoginClick, enabled = !isGoogleSignInInFlight)
            }
            AuthStateUi.Loading -> {
                SettingsAccountPanel {
                    Text(text = "Loading account...")
                }
            }
            is AuthStateUi.Error -> {
                SettingsAccountPanel(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Error: ${authState.message}",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    EnclaveIconButton(
                        onClick = onLoginClick,
                        icon = Icons.Default.AccountCircle,
                        contentDescription = "Retry Login",
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedAccountPanel(
    authState: AuthStateUi.Authenticated,
    syncIndexingStatus: SyncIndexingStatusUi,
    showSyncRetry: Boolean,
    onLogoutClick: () -> Unit,
    onRetrySyncClick: () -> Unit,
) {
    SettingsAccountPanel(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        belowRow = {
            AccountSyncStatus(
                syncIndexingStatus = syncIndexingStatus,
                showSyncRetry = showSyncRetry,
                onRetrySyncClick = onRetrySyncClick,
            )
        },
    ) {
        if (authState.user.photoUrl != null) {
            AsyncImage(
                model = authState.user.photoUrl,
                contentDescription = "Profile picture",
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(EnclaveThemeAccessor.shapes.pillShape),
            )
        } else {
            Icon(
                imageVector = Icons.Default.AccountCircle,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = authState.user.displayName ?: "User",
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
            )
            authState.user.email?.let { email ->
                Text(
                    text = email,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
        EnclaveIconButton(
            onClick = onLogoutClick,
            icon = Icons.Default.Logout,
            contentDescription = "Logout",
        )
    }
}

@Composable
private fun AccountSyncStatus(
    syncIndexingStatus: SyncIndexingStatusUi,
    showSyncRetry: Boolean,
    onRetrySyncClick: () -> Unit,
) {
    when (syncIndexingStatus) {
        SyncIndexingStatusUi.Idle -> if (showSyncRetry) IdleSyncRetry(onRetrySyncClick)
        is SyncIndexingStatusUi.Running -> {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = syncIndexingStatus.label,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.accent,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                val fraction = syncIndexingStatus.progressFraction
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = EnclaveThemeAccessor.colors.accent,
                        trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = EnclaveThemeAccessor.colors.accent,
                        trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
        is SyncIndexingStatusUi.Failed -> {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = syncIndexingStatus.message,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.error,
                    modifier = Modifier.weight(1f),
                )
                EnclaveTextButton(
                    text = "Retry",
                    onClick = onRetrySyncClick,
                )
            }
        }
    }
}

// ENC-1371: gated sign-in start enqueued no work (status Idle); reuse the Retry action.
@Composable
private fun IdleSyncRetry(onRetrySyncClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
    ) {
        EnclaveTextButton(
            text = "Retry",
            onClick = onRetrySyncClick,
        )
    }
}

@Composable
internal fun SettingsAccountPanel(
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    belowRow: (@Composable () -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    EnclavePanel {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = verticalAlignment,
            horizontalArrangement = horizontalArrangement,
            content = content,
        )
        if (belowRow != null) {
            belowRow()
        }
    }
}

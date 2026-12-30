package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.R
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusComponentMetrics
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private const val GITHUB_DISCONNECT_FOOTNOTE = "Access is granted per repository on GitHub."
private const val GITHUB_TILE_BG_ALPHA = 0.08f

@Composable
internal fun GitHubConnectionSection(
    state: GitHubSectionUiState,
    actions: GitHubSectionActions,
    modifier: Modifier = Modifier,
) {
    if (state is GitHubSectionUiState.Hidden) return
    Column(modifier = modifier.fillMaxWidth()) {
        EnclaveSectionHeader(text = "GitHub")
        EnclavePanel {
            Column(
                modifier = Modifier.fillMaxWidth().padding(ShippopotamusSpacing.s16),
            ) {
                when (state) {
                    GitHubSectionUiState.Hidden -> Unit
                    GitHubSectionUiState.Loading ->
                        Text(
                            text = "Loading your GitHub connection...",
                            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                            color = EnclaveThemeAccessor.colors.textMuted,
                        )
                    is GitHubSectionUiState.Failed -> GitHubFailedContent(state = state, actions = actions)
                    is GitHubSectionUiState.Disconnected ->
                        GitHubDisconnectedContent(state = state, actions = actions)
                    is GitHubSectionUiState.Connected -> GitHubConnectedContent(state = state, actions = actions)
                }
            }
        }
    }
}

@Composable
private fun GitHubStatusRow(
    title: String,
    statusLabel: String? = null,
    statusDotColor: Color? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(EnclaveThemeAccessor.iconTileSize)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .background(EnclaveThemeAccessor.colors.textPrimary.copy(alpha = GITHUB_TILE_BG_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_github),
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = title,
            style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (statusLabel != null && statusDotColor != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusDotColor),
                )
                Text(
                    text = statusLabel,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.GitHubConnectedContent(
    state: GitHubSectionUiState.Connected,
    actions: GitHubSectionActions,
) {
    GitHubStatusRow(
        title = state.accountLogin,
        statusLabel = "Connected",
        statusDotColor = EnclaveThemeAccessor.colors.success,
    )
    EnclaveDivider(modifier = Modifier.padding(top = 14.dp))
    if (state.repositories.isEmpty()) {
        Text(
            text = "No repositories yet",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 22.dp),
        )
    } else {
        Text(
            text =
                if (state.repositories.size == 1) {
                    "1 repository"
                } else {
                    "${state.repositories.size} repositories"
                },
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
        )
        state.repositories.forEachIndexed { index, repository ->
            GitHubRepositoryRow(
                name = repository,
                onClick = actions.onConnect,
            )
            if (index < state.repositories.lastIndex) {
                EnclaveDivider()
            }
        }
    }
    state.message?.let { GitHubErrorText(it, modifier = Modifier.padding(top = ShippopotamusSpacing.s12)) }
    EnclavePrimaryButton(
        text = "Add repositories",
        onClick = actions.onConnect,
        modifier = if (state.repositories.isEmpty()) Modifier else Modifier.padding(top = 18.dp),
    )
    EnclaveTextButton(
        text = "Disconnect",
        onClick = actions.onDisconnect,
        enabled = !state.isBusy,
        color = EnclaveThemeAccessor.colors.textMuted,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp),
    )
    Text(
        text = GITHUB_DISCONNECT_FOOTNOTE,
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp),
    )
}

@Composable
private fun GitHubRepositoryRow(
    name: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = ShippopotamusComponentMetrics.minTouchTarget)
                .clickable(onClick = onClick)
                .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        Text(
            text = name,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun GitHubDisconnectedContent(
    state: GitHubSectionUiState.Disconnected,
    actions: GitHubSectionActions,
) {
    GitHubStatusRow(title = "Not connected")
    Text(
        text = "Connect GitHub so coding sessions can work with your repositories.",
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = EnclaveThemeAccessor.colors.textMuted,
        modifier = Modifier.padding(top = ShippopotamusSpacing.s12),
    )
    state.message?.let { GitHubErrorText(it, modifier = Modifier.padding(top = ShippopotamusSpacing.s12)) }
    EnclavePrimaryButton(
        text = "Connect GitHub",
        onClick = actions.onConnect,
        modifier = Modifier.padding(top = 18.dp),
    )
}

@Composable
private fun ColumnScope.GitHubFailedContent(
    state: GitHubSectionUiState.Failed,
    actions: GitHubSectionActions,
) {
    GitHubStatusRow(
        title = "GitHub",
        statusLabel = "Couldn't load",
        statusDotColor = EnclaveThemeAccessor.colors.error,
    )
    EnclaveDivider(modifier = Modifier.padding(top = 14.dp))
    GitHubErrorText(state.message, modifier = Modifier.padding(top = 14.dp))
    EnclaveTextButton(
        text = "Retry",
        onClick = actions.onRetry,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp),
    )
}

@Composable
private fun GitHubErrorText(
    message: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = message,
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onErrorContainer,
        modifier = modifier,
    )
}

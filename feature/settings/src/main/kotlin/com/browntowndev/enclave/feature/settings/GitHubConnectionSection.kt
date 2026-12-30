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

internal const val GITHUB_DISCONNECTED_PROMPT_COPY =
    "Connect GitHub so coding sessions can work with your repositories."
private const val GITHUB_DISCONNECT_FOOTNOTE = "Access is granted per repository on GitHub."
private const val GITHUB_TILE_BG_ALPHA = 0.08f

private data class GitHubStatusIndicator(
    val label: String,
    val dotColor: Color,
)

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
    status: GitHubStatusIndicator? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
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
        if (status != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(status.dotColor),
                )
                Text(
                    text = status.label,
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
        status =
            GitHubStatusIndicator(
                label = "Connected",
                dotColor = EnclaveThemeAccessor.colors.success,
            ),
    )
    EnclaveDivider(modifier = Modifier.padding(top = ShippopotamusSpacing.s12))
    if (state.repositories.isEmpty()) {
        Text(
            text = "No repositories yet",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = ShippopotamusSpacing.s24),
        )
    } else {
        GitHubRepositoryList(
            repositories = state.repositories,
            enabled = !state.isBusy,
            onRepositoryClick = actions.onConnect,
        )
    }
    state.message?.let { GitHubErrorText(it, modifier = Modifier.padding(top = ShippopotamusSpacing.s12)) }
    EnclavePrimaryButton(
        text = "Add repositories",
        onClick = actions.onConnect,
        enabled = !state.isBusy,
        modifier =
            if (state.repositories.isEmpty() && state.message == null) {
                Modifier
            } else {
                Modifier.padding(top = ShippopotamusSpacing.s16)
            },
    )
    EnclaveTextButton(
        text = "Disconnect",
        onClick = actions.onDisconnect,
        enabled = !state.isBusy,
        color = EnclaveThemeAccessor.colors.textMuted,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = ShippopotamusSpacing.s8),
    )
    Text(
        text = GITHUB_DISCONNECT_FOOTNOTE,
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = ShippopotamusSpacing.s8),
    )
}

@Composable
private fun GitHubRepositoryList(
    repositories: List<String>,
    enabled: Boolean,
    onRepositoryClick: () -> Unit,
) {
    Text(
        text = if (repositories.size == 1) "1 repository" else "${repositories.size} repositories",
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
        modifier = Modifier.padding(top = ShippopotamusSpacing.s12, bottom = ShippopotamusSpacing.s4),
    )
    repositories.forEachIndexed { index, repository ->
        GitHubRepositoryRow(
            name = repository,
            enabled = enabled,
            onClick = onRepositoryClick,
        )
        if (index < repositories.lastIndex) {
            EnclaveDivider()
        }
    }
}

@Composable
private fun GitHubRepositoryRow(
    name: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = ShippopotamusComponentMetrics.minTouchTarget)
                .clickable(enabled = enabled, onClick = onClick),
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
        text = GITHUB_DISCONNECTED_PROMPT_COPY,
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = EnclaveThemeAccessor.colors.textMuted,
        modifier = Modifier.padding(top = ShippopotamusSpacing.s12),
    )
    state.message?.let { GitHubErrorText(it, modifier = Modifier.padding(top = ShippopotamusSpacing.s12)) }
    EnclavePrimaryButton(
        text = "Connect GitHub",
        onClick = actions.onConnect,
        modifier = Modifier.padding(top = ShippopotamusSpacing.s16),
    )
}

@Composable
private fun ColumnScope.GitHubFailedContent(
    state: GitHubSectionUiState.Failed,
    actions: GitHubSectionActions,
) {
    GitHubStatusRow(
        title = "GitHub",
        status =
            GitHubStatusIndicator(
                label = "Couldn't load",
                dotColor = EnclaveThemeAccessor.colors.error,
            ),
    )
    EnclaveDivider(modifier = Modifier.padding(top = ShippopotamusSpacing.s12))
    GitHubErrorText(state.message, modifier = Modifier.padding(top = ShippopotamusSpacing.s12))
    EnclaveTextButton(
        text = "Retry",
        onClick = actions.onRetry,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = ShippopotamusSpacing.s8),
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
        color = EnclaveThemeAccessor.colors.error,
        modifier = modifier,
    )
}

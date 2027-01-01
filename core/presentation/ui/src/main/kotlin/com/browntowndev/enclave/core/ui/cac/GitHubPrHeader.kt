package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** PR title, lifecycle, author, and branch identity (ENC-1068). */
@Composable
fun GitHubPrHeader(
    state: GitHubPrLoadUi<GitHubPrHeaderContentUi>,
    copy: GitHubPrHeaderCopy,
    actions: GitHubPrHeaderActions = GitHubPrHeaderActions(),
    modifier: Modifier = Modifier,
) {
    GitHubPrLoadPanel(
        state = state,
        copy =
            GitHubPrLoadCopy(
                title = copy.title,
                loading = copy.loading,
                empty = copy.empty,
            ),
        modifier = modifier,
    ) { content ->
        GitHubPrHeaderReady(content, copy, actions)
    }
}

@Immutable
data class GitHubPrHeaderCopy(
    val title: String,
    val loading: String,
    val empty: String,
    val authorLine: (String) -> String,
    val identityLine: (String, Int) -> String,
    val branchLine: (String, String) -> String,
    val stateLabel: (GitHubPrLifecycleUi) -> String,
    /** "Pull request · i of n" subtitle (ENC-1428); shown only when the position is present. */
    val positionLine: (Int, Int) -> String,
    /** Semantics label for the position switcher row (ENC-1428). */
    val switcherLabel: String,
)

@Immutable
data class GitHubPrHeaderActions(
    /** Opens the session PR list sheet (ENC-1428); wired only when a position switcher can show. */
    val onOpenPrSwitcher: () -> Unit = {},
)

@Composable
private fun GitHubPrHeaderReady(
    content: GitHubPrHeaderContentUi,
    copy: GitHubPrHeaderCopy,
    actions: GitHubPrHeaderActions,
) {
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    Row(
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EnclaveBadge(label = copy.stateLabel(content.state))
        Text(
            text = copy.identityLine(content.repoSlug, content.number),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
    content.position?.let { position ->
        GitHubPrPositionSwitcher(position = position, copy = copy, actions = actions)
    }
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    Text(
        text = content.title,
        style = EnclaveThemeAccessor.spec.typography.titleMedium,
        color = EnclaveThemeAccessor.colors.textPrimary,
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
    Text(
        text = copy.authorLine(content.authorLogin),
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
    Text(
        text = copy.branchLine(content.headBranch, content.baseBranch),
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
    if (content.body.isNotBlank()) {
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Text(
            text = content.body,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
    }
}

/** "Pull request · i of n" switcher subtitle (ENC-1428): a 48dp button row back to the PR list sheet. */
@Composable
private fun GitHubPrPositionSwitcher(
    position: GitHubPrPositionUi,
    copy: GitHubPrHeaderCopy,
    actions: GitHubPrHeaderActions,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .semantics(mergeDescendants = true) { contentDescription = copy.switcherLabel }
                .clickable(role = Role.Button, onClick = actions.onOpenPrSwitcher),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = copy.positionLine(position.index, position.total),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s4))
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.size(20.dp),
        )
    }
}

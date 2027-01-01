package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** PR title, lifecycle, author, and branch identity (ENC-1068). */
@Composable
fun GitHubPrHeader(
    state: GitHubPrLoadUi<GitHubPrHeaderContentUi>,
    copy: GitHubPrHeaderCopy,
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
        GitHubPrHeaderReady(content, copy)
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
)

@Composable
private fun GitHubPrHeaderReady(
    content: GitHubPrHeaderContentUi,
    copy: GitHubPrHeaderCopy,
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

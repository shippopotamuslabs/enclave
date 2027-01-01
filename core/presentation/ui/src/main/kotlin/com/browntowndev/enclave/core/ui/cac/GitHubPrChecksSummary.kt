package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Checks overall status and per-run rows (ENC-1068). */
@Composable
fun GitHubPrChecksSummary(
    state: GitHubPrLoadUi<GitHubPrChecksContentUi>,
    copy: GitHubPrChecksCopy,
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
        GitHubPrChecksReady(content, copy)
    }
}

@Immutable
data class GitHubPrChecksCopy(
    val title: String,
    val loading: String,
    val empty: String,
    val overallLabel: (GitHubPrChecksOverallUi) -> String,
    val runLabel: (GitHubPrCheckRunUi) -> String,
)

@Composable
private fun GitHubPrChecksReady(
    content: GitHubPrChecksContentUi,
    copy: GitHubPrChecksCopy,
) {
    val overallColor =
        when (content.overall) {
            GitHubPrChecksOverallUi.Passing -> EnclaveThemeAccessor.colors.success
            GitHubPrChecksOverallUi.Failing -> EnclaveThemeAccessor.colors.error
            GitHubPrChecksOverallUi.Pending,
            GitHubPrChecksOverallUi.None,
            -> EnclaveThemeAccessor.colors.textPrimary
        }
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    Text(
        text = copy.overallLabel(content.overall),
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = overallColor,
    )
    content.runs.forEach { run ->
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
        Text(
            text = copy.runLabel(run),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

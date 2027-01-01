package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Review decision and conversation counts (ENC-1068). */
@Composable
fun GitHubPrReviewState(
    state: GitHubPrLoadUi<GitHubPrReviewContentUi>,
    copy: GitHubPrReviewCopy,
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
        GitHubPrReviewReady(content, copy)
    }
}

@Immutable
data class GitHubPrReviewCopy(
    val title: String,
    val loading: String,
    val empty: String,
    val decisionLabel: (GitHubPrReviewDecisionUi) -> String,
    val conversationLine: (Int, Int) -> String,
)

@Composable
private fun GitHubPrReviewReady(
    content: GitHubPrReviewContentUi,
    copy: GitHubPrReviewCopy,
) {
    val decisionColor =
        when (content.decision) {
            GitHubPrReviewDecisionUi.Approved -> EnclaveThemeAccessor.colors.success
            GitHubPrReviewDecisionUi.ChangesRequested -> EnclaveThemeAccessor.colors.error
            GitHubPrReviewDecisionUi.None,
            GitHubPrReviewDecisionUi.ReviewRequired,
            GitHubPrReviewDecisionUi.Commented,
            -> EnclaveThemeAccessor.colors.textPrimary
        }
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    Text(
        text = copy.decisionLabel(content.decision),
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = decisionColor,
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
    Text(
        text = copy.conversationLine(content.conversationCount, content.unresolvedConversationCount),
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}

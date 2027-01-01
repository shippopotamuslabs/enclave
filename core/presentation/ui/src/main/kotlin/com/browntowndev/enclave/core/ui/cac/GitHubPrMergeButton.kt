package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Merge action that stays disabled unless the model reports Ready (ENC-1068). */
@Composable
fun GitHubPrMergeButton(
    state: GitHubPrLoadUi<GitHubPrMergeContentUi>,
    copy: GitHubPrMergeCopy,
    actions: GitHubPrMergeActions,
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
        GitHubPrMergeReady(content, copy, actions)
    }
}

@Immutable
data class GitHubPrMergeCopy(
    val title: String,
    val loading: String,
    val empty: String,
    val mergeAction: String,
    val blockedLabel: (GitHubPrMergeBlockReasonUi) -> String,
)

@Immutable
data class GitHubPrMergeActions(
    val onMerge: () -> Unit = {},
)

@Composable
private fun GitHubPrMergeReady(
    content: GitHubPrMergeContentUi,
    copy: GitHubPrMergeCopy,
    actions: GitHubPrMergeActions,
) {
    val ready = content is GitHubPrMergeContentUi.Ready
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    if (content is GitHubPrMergeContentUi.Blocked) {
        Text(
            text = copy.blockedLabel(content.reason),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.error,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    }
    EnclavePrimaryButton(
        text = copy.mergeAction,
        onClick = actions.onMerge,
        enabled = ready,
    )
}

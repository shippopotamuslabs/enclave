package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Presentation state for the in-chat environment approval prompt (ENC-814). */
@Immutable
data class CacEnvironmentApprovalPromptUiState(
    val environmentName: String,
    val repoSlug: String,
)

/** Caller-supplied copy for [CacEnvironmentApprovalPromptCard]. */
@Immutable
data class CacEnvironmentApprovalPromptCopy(
    val title: String,
    val body: (environmentName: String, repoSlug: String) -> String,
    val goToApprovalAction: String,
)

/** Grouped callbacks for [CacEnvironmentApprovalPromptCard]. */
@Immutable
data class CacEnvironmentApprovalPromptActions(
    val onGoToApproval: () -> Unit = {},
)

/**
 * In-chat approval prompt (ENC-814): the agent finished configuring an
 * environment and the user still has to approve it. The approval itself
 * lives on the workbench review surface; this card only carries the
 * notification and the "Go to approval" deep-link action.
 */
@Composable
fun CacEnvironmentApprovalPromptCard(
    state: CacEnvironmentApprovalPromptUiState,
    copy: CacEnvironmentApprovalPromptCopy,
    actions: CacEnvironmentApprovalPromptActions,
    modifier: Modifier = Modifier,
) {
    CacCardPanel(title = copy.title, modifier = modifier, icon = Icons.Default.CheckCircle) {
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Text(
            text = copy.body(state.environmentName, state.repoSlug),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
        EnclavePrimaryButton(
            text = copy.goToApprovalAction,
            onClick = actions.onGoToApproval,
        )
    }
}

package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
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
    EnclavePanel(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
                Text(
                    text = copy.title,
                    style = EnclaveThemeAccessor.spec.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
            }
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
}

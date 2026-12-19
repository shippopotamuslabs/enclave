package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Presentation state for the workbench setup entry card (ENC-814). */
@Immutable
data class CacWorkbenchActionsUiState(
    val selectedRepository: String? = null,
)

/** Caller-supplied copy for [CacWorkbenchActionsCard]. */
@Immutable
data class CacWorkbenchActionsCopy(
    val title: String,
    val noRepositoryBody: String,
    val repositoryBody: (String) -> String,
    val setupWithAgentAction: String,
    val manualConfigureAction: String,
)

/** Grouped callbacks for [CacWorkbenchActionsCard]. */
@Immutable
data class CacWorkbenchActions(
    val onSetupWithAgent: () -> Unit = {},
    val onManualConfigure: () -> Unit = {},
)

/**
 * Workbench entry card (ENC-814): after the user picks a repository with
 * [GitHubRepoPicker], this card offers the two setup paths, agent-assisted
 * or manual configuration. Both actions stay disabled until a repository
 * is selected.
 */
@Composable
fun CacWorkbenchActionsCard(
    state: CacWorkbenchActionsUiState,
    copy: CacWorkbenchActionsCopy,
    actions: CacWorkbenchActions,
    modifier: Modifier = Modifier,
) {
    EnclavePanel(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
            Text(
                text = copy.title,
                style = EnclaveThemeAccessor.spec.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            Text(
                text =
                    state.selectedRepository?.let { copy.repositoryBody(it) }
                        ?: copy.noRepositoryBody,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            EnclavePrimaryButton(
                text = copy.setupWithAgentAction,
                onClick = actions.onSetupWithAgent,
                enabled = state.selectedRepository != null,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            EnclaveSecondaryButton(
                text = copy.manualConfigureAction,
                onClick = actions.onManualConfigure,
                enabled = state.selectedRepository != null,
            )
        }
    }
}

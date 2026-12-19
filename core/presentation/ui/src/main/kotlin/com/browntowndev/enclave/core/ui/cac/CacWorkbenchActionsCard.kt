package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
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
 * or manual configuration. Both actions stay disabled until a non-blank
 * repository is selected; a blank string counts as no repository.
 */
@Composable
fun CacWorkbenchActionsCard(
    state: CacWorkbenchActionsUiState,
    copy: CacWorkbenchActionsCopy,
    actions: CacWorkbenchActions,
    modifier: Modifier = Modifier,
) {
    val repository = state.selectedRepository?.takeIf { it.isNotBlank() }
    CacCardPanel(title = copy.title, modifier = modifier) {
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Text(
            text = repository?.let { copy.repositoryBody(it) } ?: copy.noRepositoryBody,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
        EnclavePrimaryButton(
            text = copy.setupWithAgentAction,
            onClick = actions.onSetupWithAgent,
            enabled = repository != null,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        EnclaveSecondaryButton(
            text = copy.manualConfigureAction,
            onClick = actions.onManualConfigure,
            enabled = repository != null,
        )
    }
}

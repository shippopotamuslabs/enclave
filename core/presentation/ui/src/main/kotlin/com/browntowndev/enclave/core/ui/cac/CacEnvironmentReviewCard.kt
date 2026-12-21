package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Presentation status for the workbench environment review surface (ENC-814). */
enum class CacEnvironmentReviewStatusUi {
    Draft,
    PendingApproval,
    Approved,
    Publishing,
    Published,
    Unknown,
}

/** Presentation state for the workbench environment review surface (ENC-814). */
@Immutable
data class CacEnvironmentReviewUiState(
    val name: String,
    val repoSlug: String,
    val computeLabel: String,
    val computeDetail: String,
    val setupScript: String,
    val scriptHash: String,
    val status: CacEnvironmentReviewStatusUi,
    val isApproving: Boolean = false,
    val errorMessage: String? = null,
)

/** Caller-supplied copy for [CacEnvironmentReviewCard]. */
@Immutable
data class CacEnvironmentReviewCopy(
    val title: String,
    val nameLabel: String,
    val repositoryLabel: String,
    val computeLabel: String,
    val setupScriptLabel: String,
    val scriptHashLabel: String,
    val statusLabel: String,
    val approveAction: String,
    val approvedAction: String,
    val statusText: (CacEnvironmentReviewStatusUi) -> String,
)

/** Grouped callbacks for [CacEnvironmentReviewCard]. */
@Immutable
data class CacEnvironmentReviewActions(
    val onApprove: () -> Unit = {},
)

/**
 * Workbench review surface (ENC-814): the user reviews the environment name,
 * repository, compute size, setup script, and script hash, then taps
 * Approve. Approval itself binds to the reviewed revision in the caller's
 * use case; this card only renders the summary and reports the tap.
 */
@Composable
fun CacEnvironmentReviewCard(
    state: CacEnvironmentReviewUiState,
    copy: CacEnvironmentReviewCopy,
    actions: CacEnvironmentReviewActions,
    modifier: Modifier = Modifier,
) {
    val isApproved =
        state.status == CacEnvironmentReviewStatusUi.Approved ||
            state.status == CacEnvironmentReviewStatusUi.Publishing ||
            state.status == CacEnvironmentReviewStatusUi.Published
    CacCardPanel(
        title = copy.title,
        modifier = modifier,
        icon = if (isApproved) Icons.Default.CheckCircle else null,
    ) {
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
        ReviewRow(label = copy.nameLabel, value = state.name)
        ReviewRow(label = copy.repositoryLabel, value = state.repoSlug)
        if (state.computeLabel.isNotBlank()) {
            ReviewRow(label = copy.computeLabel, value = "${state.computeLabel} (${state.computeDetail})")
        }
        ReviewRow(label = copy.statusLabel, value = copy.statusText(state.status))
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Text(
            text = copy.setupScriptLabel,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Text(
            text = state.setupScript,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Text(
            text = copy.scriptHashLabel,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Text(
            text = state.scriptHash,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        state.errorMessage?.let { message ->
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.error,
            )
        }
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        EnclavePrimaryButton(
            text = if (isApproved) copy.approvedAction else copy.approveAction,
            onClick = actions.onApprove,
            enabled =
                state.status == CacEnvironmentReviewStatusUi.PendingApproval && !state.isApproving,
        )
    }
}

@Composable
private fun ReviewRow(
    label: String,
    value: String,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.width(110.dp),
        )
        Text(
            text = value,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
    }
}

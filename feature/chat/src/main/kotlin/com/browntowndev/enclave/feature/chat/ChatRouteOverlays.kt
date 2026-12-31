package com.browntowndev.enclave.feature.chat

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCard
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardActions
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardCopy
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.feature.chat.artifactexport.ArtifactExportWizardContent

@Composable
internal fun ChatPendingDialogsHost(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    onSharedChatImportCancelled: () -> Unit,
) {
    uiState.pendingOutboundToolConfirmation?.let { pending ->
        OutboundToolConfirmationDialog(
            pending = pending,
            onApprove = { viewModel.chatGenerationActions.onApproveOutboundToolConfirmation(it) },
            onDeny = { viewModel.chatGenerationActions.onDenyOutboundToolConfirmation(it) },
        )
    }
    (uiState.shareState as? ShareState.PendingImportConfirmation)?.let { pendingImport ->
        SharedChatImportDialog(
            pendingImport = pendingImport,
            onConfirm = { viewModel.chatShareActions.onConfirmSharedChatImport() },
            onCancel = {
                viewModel.chatShareActions.onCancelSharedChatImport()
                onSharedChatImportCancelled()
            },
        )
    }
}

@Composable
internal fun SharedChatImportDialog(
    pendingImport: ShareState.PendingImportConfirmation,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = { if (!pendingImport.isImporting) onCancel() },
        title = { Text(text = stringResource(R.string.shared_chat_import_confirm_title)) },
        text = {
            Text(
                text = stringResource(R.string.shared_chat_import_confirm_body, pendingImport.messageCount),
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.shared_chat_import_confirm_action),
                onClick = onConfirm,
                enabled = !pendingImport.isImporting,
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.shared_chat_import_cancel_action),
                onClick = onCancel,
                enabled = !pendingImport.isImporting,
            )
        },
    )
}

@Composable
internal fun OutboundToolConfirmationDialog(
    pending: OutboundToolConfirmationUi,
    onApprove: (String) -> Unit,
    onDeny: (String) -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = { onDeny(pending.requestId) },
        title = { Text(text = stringResource(R.string.outbound_tool_confirm_title)) },
        text = {
            Text(
                text = stringResource(R.string.outbound_tool_confirm_body, pending.toolName),
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.outbound_tool_confirm_allow),
                onClick = { onApprove(pending.requestId) },
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.outbound_tool_confirm_block),
                onClick = { onDeny(pending.requestId) },
            )
        },
    )
}

@Composable
internal fun CacStartConfirmDialog(
    confirm: CacSessionStartConfirmUi,
    onConfirmed: () -> Unit,
    onDismissed: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismissed,
        title = { Text(text = stringResource(R.string.cac_confirm_title)) },
        text = {
            Text(
                text =
                    if (confirm.project.isNotBlank()) {
                        stringResource(R.string.cac_confirm_body, confirm.environment, confirm.project)
                    } else {
                        stringResource(R.string.cac_confirm_body_no_project, confirm.environment)
                    },
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.cac_confirm_action),
                onClick = onConfirmed,
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.cac_confirm_cancel),
                onClick = onDismissed,
            )
        },
    )
}

@Composable
internal fun providerAuthCopy(): ProviderAuthCardCopy {
    val resources = LocalResources.current
    return ProviderAuthCardCopy(
        title = stringResource(R.string.provider_auth_github_title),
        waitingBody = stringResource(R.string.provider_auth_github_waiting),
        waitingBrowserBody = stringResource(R.string.provider_auth_github_waiting_browser),
        failedBody = stringResource(R.string.provider_auth_github_failed),
        connectAction = stringResource(R.string.provider_auth_github_connect),
        retryAction = stringResource(R.string.provider_auth_github_retry),
        cancelAction = stringResource(R.string.provider_auth_github_cancel),
        continueAction = stringResource(R.string.provider_auth_github_continue),
        connectedSummary = { login, count ->
            resources.getString(R.string.provider_auth_github_connected, login, count)
        },
    )
}

@Composable
internal fun ProviderAuthDialogIfPresent(
    authCard: com.browntowndev.enclave.core.ui.cac.ProviderAuthCardUiState?,
    copy: ProviderAuthCardCopy,
    actions: ProviderAuthCardActions,
    onDismissRequest: () -> Unit,
) {
    if (authCard == null) return
    Dialog(onDismissRequest = onDismissRequest) {
        ProviderAuthCard(
            state = authCard,
            copy = copy,
            actions = actions,
        )
    }
}

internal data class ArtifactExportSheetIfVisibleArgs(
    val sheet: ArtifactExportSheetState.Visible?,
    val onDismiss: () -> Unit,
    val onSelectFormat: (WizardExportFormat) -> Unit,
    val onSelectDestination: (WizardExportDestination) -> Unit,
    val onBack: () -> Unit,
    val onNext: () -> Unit,
    val onConfirmExport: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArtifactExportSheetIfVisible(
    artifactExportSheetIfVisibleArgs: ArtifactExportSheetIfVisibleArgs,
) {
    if (artifactExportSheetIfVisibleArgs.sheet == null) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    EnclaveModalBottomSheet(
        onDismissRequest = artifactExportSheetIfVisibleArgs.onDismiss,
        sheetState = sheetState,
    ) {
        ArtifactExportWizardContent(
            state = artifactExportSheetIfVisibleArgs.sheet,
            onDismiss = artifactExportSheetIfVisibleArgs.onDismiss,
            onSelectFormat = artifactExportSheetIfVisibleArgs.onSelectFormat,
            onSelectDestination = artifactExportSheetIfVisibleArgs.onSelectDestination,
            onBack = artifactExportSheetIfVisibleArgs.onBack,
            onNext = artifactExportSheetIfVisibleArgs.onNext,
            onConfirmExport = artifactExportSheetIfVisibleArgs.onConfirmExport,
        )
    }
}

package com.browntowndev.enclave.feature.chat

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.feature.chat.artifactexport.ArtifactExportWizardContent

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

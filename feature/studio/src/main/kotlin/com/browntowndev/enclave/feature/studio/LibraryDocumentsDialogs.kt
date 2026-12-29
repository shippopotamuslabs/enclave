package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/** Folder name dialog for create and rename (ENC-1086). */
@Composable
internal fun FolderNameDialog(
    title: String,
    confirmLabel: String,
    initialName: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            EnclaveOutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(text = "Folder name") },
                singleLine = true,
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = confirmLabel,
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
            )
        },
        dismissButton = {
            EnclaveTextButton(text = "Cancel", onClick = onDismiss)
        },
    )
}

/** Folder picker for moving the selection (ENC-1086); root is offered first. */
@Composable
internal fun MoveFolderPickerDialog(
    folders: List<LibraryFolderUi>,
    onDismiss: () -> Unit,
    onFolderSelected: (String?) -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Move to folder") },
        text = {
            Column {
                PickerRow(label = "No folder (Documents root)") { onFolderSelected(null) }
                folders.forEach { folder ->
                    PickerRow(label = folder.name) { onFolderSelected(folder.id) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            EnclaveTextButton(text = "Cancel", onClick = onDismiss)
        },
    )
}

@Composable
private fun PickerRow(
    label: String,
    onClick: () -> Unit,
) {
    EnclaveTextButton(
        text = label,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Destructive-action confirmation (ENC-1086): delete always asks first. */
@Composable
internal fun ConfirmDeleteDialog(
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Delete?") },
        text = { Text(text = message) },
        confirmButton = {
            EnclaveTextButton(text = "Delete", onClick = onConfirm)
        },
        dismissButton = {
            EnclaveTextButton(text = "Cancel", onClick = onDismiss)
        },
    )
}

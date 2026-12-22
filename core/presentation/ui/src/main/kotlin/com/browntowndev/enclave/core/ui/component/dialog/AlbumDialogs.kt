package com.browntowndev.enclave.core.ui.component.dialog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton

/**
 * Album dialogs on the shared [EnclaveAlertDialog] spec chrome (ENC-443
 * chrome, wrapper extracted ENC-446): container shape from the spec's
 * `panel` role (UI_DESIGN_SPEC §1.4.5 maps dialogs to the medium/panel
 * role; Neo panel is 4.dp, identical to the former bridge `extraLarge`
 * value under Neo), container color from `surfaceRaised`, and title/text
 * content colors from `textPrimary`/`textMuted`. The text field and
 * buttons are the Enclave primitives (ENC-794 slice B1-a).
 */
@Composable
fun AddAlbumDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var albumName by rememberSaveable { mutableStateOf("") }
    val trimmedName = albumName.trim()
    EnclaveAlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = { Text(text = "New Album") },
        text = {
            EnclaveOutlinedTextField(
                value = albumName,
                onValueChange = { albumName = it },
                label = { Text(text = "Album name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = "Confirm",
                onClick = { onConfirm(trimmedName) },
                enabled = trimmedName.isNotEmpty(),
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = "Cancel",
                onClick = onDismiss,
            )
        },
    )
}

@Composable
fun RenameAlbumDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var albumName by rememberSaveable { mutableStateOf(currentName) }
    val trimmedName = albumName.trim()
    EnclaveAlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = { Text(text = "Rename Album") },
        text = {
            EnclaveOutlinedTextField(
                value = albumName,
                onValueChange = { albumName = it },
                label = { Text(text = "Album name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = "Confirm",
                onClick = { onConfirm(trimmedName) },
                enabled = trimmedName.isNotEmpty() && trimmedName != currentName,
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = "Cancel",
                onClick = onDismiss,
            )
        },
    )
}

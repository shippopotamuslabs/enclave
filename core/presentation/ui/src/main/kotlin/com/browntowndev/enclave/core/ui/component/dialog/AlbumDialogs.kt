package com.browntowndev.enclave.core.ui.component.dialog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    AlbumNameDialog(
        title = "New Album",
        initialName = "",
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        modifier = modifier,
        isConfirmEnabled = { it.isNotEmpty() },
    )
}

@Composable
fun RenameAlbumDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AlbumNameDialog(
        title = "Rename Album",
        initialName = currentName,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        modifier = modifier,
        isConfirmEnabled = { it.isNotEmpty() && it != currentName },
    )
}

@Composable
private fun AlbumNameDialog(
    title: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
    isConfirmEnabled: (String) -> Boolean,
) {
    var albumName by rememberSaveable { mutableStateOf(initialName) }
    val trimmedName = albumName.trim()
    EnclaveAlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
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
                enabled = isConfirmEnabled(trimmedName),
                modifier = Modifier.heightIn(min = 48.dp),
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = "Cancel",
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            )
        },
    )
}

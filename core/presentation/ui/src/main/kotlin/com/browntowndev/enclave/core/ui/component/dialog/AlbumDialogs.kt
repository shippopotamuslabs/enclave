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
        albumNameDialogArgs = AlbumNameDialogArgs(
            title = "New Album",
            initialName = "",
            onDismiss = onDismiss,
            onConfirm = onConfirm,
            isConfirmEnabled = { it.isNotEmpty() },
        ),
        modifier = modifier,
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
        albumNameDialogArgs = AlbumNameDialogArgs(
            title = "Rename Album",
            initialName = currentName,
            onDismiss = onDismiss,
            onConfirm = onConfirm,
            isConfirmEnabled = { it.isNotEmpty() && it != currentName },
        ),
        modifier = modifier,
    )
}

private data class AlbumNameDialogArgs(
    val title: String,
    val initialName: String,
    val onDismiss: () -> Unit,
    val onConfirm: (String) -> Unit,
    val isConfirmEnabled: (String) -> Boolean,
)

@Composable
private fun AlbumNameDialog(
    albumNameDialogArgs: AlbumNameDialogArgs,
    modifier: Modifier = Modifier,
) {
    var albumName by rememberSaveable { mutableStateOf(albumNameDialogArgs.initialName) }
    val trimmedName = albumName.trim()
    EnclaveAlertDialog(
        modifier = modifier,
        onDismissRequest = albumNameDialogArgs.onDismiss,
        title = { Text(text = albumNameDialogArgs.title) },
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
                onClick = { albumNameDialogArgs.onConfirm(trimmedName) },
                enabled = albumNameDialogArgs.isConfirmEnabled(trimmedName),
                modifier = Modifier.heightIn(min = 48.dp),
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = "Cancel",
                onClick = albumNameDialogArgs.onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            )
        },
    )
}

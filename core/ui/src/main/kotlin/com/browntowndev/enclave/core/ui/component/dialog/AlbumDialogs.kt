package com.browntowndev.enclave.core.ui.component.dialog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Album dialogs on spec chrome (ENC-443): container shape from the spec's
 * `panel` role (UI_DESIGN_SPEC §1.4.5 maps dialogs to the medium/panel
 * role; Neo panel is 4.dp, identical to the former bridge `extraLarge`
 * value under Neo), container color from `surfaceRaised`, and title/text
 * content colors from `textPrimary`/`textMuted`. The text field and
 * buttons stay bridge-fed Material primitives.
 */
@Composable
fun AddAlbumDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var albumName by rememberSaveable { mutableStateOf("") }
    val trimmedName = albumName.trim()
    val spec = EnclaveThemeAccessor.spec

    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        shape = spec.shapes.panel,
        containerColor = spec.colors.surfaceRaised,
        titleContentColor = spec.colors.textPrimary,
        textContentColor = spec.colors.textMuted,
        title = { Text(text = "New Album") },
        text = {
            OutlinedTextField(
                value = albumName,
                onValueChange = { albumName = it },
                label = { Text(text = "Album name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmedName) },
                enabled = trimmedName.isNotEmpty(),
            ) {
                Text(text = "Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel")
            }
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
    val spec = EnclaveThemeAccessor.spec

    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        shape = spec.shapes.panel,
        containerColor = spec.colors.surfaceRaised,
        titleContentColor = spec.colors.textPrimary,
        textContentColor = spec.colors.textMuted,
        title = { Text(text = "Rename Album") },
        text = {
            OutlinedTextField(
                value = albumName,
                onValueChange = { albumName = it },
                label = { Text(text = "Album name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmedName) },
                enabled = trimmedName.isNotEmpty() && trimmedName != currentName,
            ) {
                Text(text = "Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel")
            }
        },
    )
}

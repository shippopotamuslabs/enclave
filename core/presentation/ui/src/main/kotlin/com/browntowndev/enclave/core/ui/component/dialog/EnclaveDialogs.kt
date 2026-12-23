package com.browntowndev.enclave.core.ui.component.dialog

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Alert dialog on spec chrome (ENC-443, extracted ENC-446): the four
 * chrome values every spec dialog hand-wrote — `panel` shape (UI_DESIGN_SPEC
 * §1.4.5 maps dialogs to the medium/panel role), `surfaceRaised` container,
 * `textPrimary` title color, and `textMuted` text color — plus an explicit
 * `0.dp` tonal elevation (the Material 3 default, pinned so a library
 * default change cannot silently restyle dialogs). Callers supply only the
 * content slots; buttons stay bridge-fed Material/spec primitives.
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveAlertDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val spec = EnclaveThemeAccessor.spec

    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        title = title,
        text = text,
        icon = icon,
        properties = properties,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        shape = spec.shapes.panel,
        containerColor = spec.colors.surfaceRaised,
        titleContentColor = spec.colors.textPrimary,
        textContentColor = spec.colors.textMuted,
        tonalElevation = 0.dp,
    )
}

/**
 * Destructive confirmation dialog (ENC-793): the repeated delete-dialog
 * shape — a title, a message, an error-colored confirm [EnclaveTextButton]
 * and a plain cancel button — on [EnclaveAlertDialog] chrome. Callers with
 * bespoke needs (bold titles, button test tags, in-flight progress text,
 * a non-error confirm color) keep using [EnclaveAlertDialog] directly.
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveConfirmDialog(
    title: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    message: String? = null,
    confirmLabel: String = "Delete",
    confirmColor: Color = EnclaveThemeAccessor.colors.error,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text(text = title) },
        text = message?.let { msg -> { Text(text = msg) } },
        confirmButton = {
            EnclaveTextButton(
                text = confirmLabel,
                onClick = onConfirm,
                color = confirmColor,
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

@Preview(showBackground = true)
@Composable
private fun EnclaveConfirmDialogTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveConfirmDialog(
            title = "Delete Chat?",
            message = "This chat will be permanently deleted. This action cannot be undone.",
            onConfirm = {},
            onDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveConfirmDialogTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveConfirmDialog(
            title = "Delete Chat?",
            message = "This chat will be permanently deleted. This action cannot be undone.",
            onConfirm = {},
            onDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveConfirmDialogNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveConfirmDialog(
            title = "Delete Chat?",
            message = "This chat will be permanently deleted. This action cannot be undone.",
            onConfirm = {},
            onDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveConfirmDialogNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveConfirmDialog(
            title = "Delete Chat?",
            message = "This chat will be permanently deleted. This action cannot be undone.",
            onConfirm = {},
            onDismiss = {},
        )
    }
}

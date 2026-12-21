package com.browntowndev.enclave.core.ui.component.dialog

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
 * shape — a title, a message (or a custom [text] slot), an error-colored
 * confirm [EnclaveTextButton] and a cancel button — on [EnclaveAlertDialog]
 * chrome. Call sites that shipped different values pass them explicitly
 * (custom [properties] and [buttonsEnabled] for an in-flight delete, button
 * [confirmModifier]/[dismissModifier] test tags, a non-error
 * [confirmColor] — null keeps the text button's own default color —
 * a bold title) so rendering is unchanged.
 */
@Composable
fun EnclaveConfirmDialog(
    title: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    message: String? = null,
    confirmLabel: String = "Delete",
    confirmColor: Color? = EnclaveThemeAccessor.colors.error,
    dismissColor: Color? = null,
    boldTitle: Boolean = false,
    buttonsEnabled: Boolean = true,
    properties: DialogProperties = DialogProperties(),
    confirmModifier: Modifier = Modifier,
    dismissModifier: Modifier = Modifier,
    text: (@Composable () -> Unit)? = null,
) {
    val textContent: (@Composable () -> Unit)? =
        when {
            text != null -> text
            message != null -> {
                { Text(text = message) }
            }
            else -> null
        }
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        properties = properties,
        title = {
            if (boldTitle) {
                Text(text = title, fontWeight = FontWeight.Bold)
            } else {
                Text(text = title)
            }
        },
        text = textContent,
        confirmButton = {
            if (confirmColor != null) {
                EnclaveTextButton(
                    text = confirmLabel,
                    onClick = onConfirm,
                    enabled = buttonsEnabled,
                    color = confirmColor,
                    modifier = confirmModifier,
                )
            } else {
                EnclaveTextButton(
                    text = confirmLabel,
                    onClick = onConfirm,
                    enabled = buttonsEnabled,
                    modifier = confirmModifier,
                )
            }
        },
        dismissButton = {
            if (dismissColor != null) {
                EnclaveTextButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    enabled = buttonsEnabled,
                    color = dismissColor,
                    modifier = dismissModifier,
                )
            } else {
                EnclaveTextButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    enabled = buttonsEnabled,
                    modifier = dismissModifier,
                )
            }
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

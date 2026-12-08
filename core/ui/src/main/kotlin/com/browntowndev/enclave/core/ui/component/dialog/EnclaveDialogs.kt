package com.browntowndev.enclave.core.ui.component.dialog

import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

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

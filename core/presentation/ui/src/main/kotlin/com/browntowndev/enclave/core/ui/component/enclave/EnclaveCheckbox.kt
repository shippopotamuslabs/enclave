package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Canonical spec checkbox: checked state uses the accent token, unchecked
 * and checkmark colors are parameterized. A null [checkmarkColor] omits the
 * checkmarkColor argument entirely, preserving Material defaults.
 */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    uncheckedColor: Color = EnclaveThemeAccessor.colors.textMuted,
    checkmarkColor: Color? = EnclaveThemeAccessor.colors.onAccent,
) {
    val checkedColor = EnclaveThemeAccessor.colors.accent
    if (checkmarkColor != null) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors =
                CheckboxDefaults.colors(
                    checkedColor = checkedColor,
                    checkmarkColor = checkmarkColor,
                    uncheckedColor = uncheckedColor,
                ),
            modifier = modifier,
        )
    } else {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors =
                CheckboxDefaults.colors(
                    checkedColor = checkedColor,
                    uncheckedColor = uncheckedColor,
                ),
            modifier = modifier,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveCheckboxPreview() {
    EnclaveTheme {
        EnclaveCheckbox(
            checked = true,
            onCheckedChange = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveCheckboxDefaultCheckmarkPreview() {
    EnclaveTheme {
        EnclaveCheckbox(
            checked = true,
            onCheckedChange = {},
            uncheckedColor = EnclaveThemeAccessor.colors.borderSubtle,
            checkmarkColor = null,
        )
    }
}

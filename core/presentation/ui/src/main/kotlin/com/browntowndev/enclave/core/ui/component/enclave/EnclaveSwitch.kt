package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * Canonical bare switch (ENC-779): the control-slot counterpart to
 * [EnclaveToggleRow] for call sites that already supply their own label
 * row (settings `SettingRow` controls, toggleable parent rows). Rendering
 * is the Material switch with default colors, exactly as the raw feature
 * call sites shipped; a null [onCheckedChange] leaves the state change to
 * a parent `toggleable` row, as before.
 */
@Composable
fun EnclaveSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
    )
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSwitchPreview() {
    EnclaveTheme {
        EnclaveSwitch(
            checked = true,
            onCheckedChange = {},
        )
    }
}

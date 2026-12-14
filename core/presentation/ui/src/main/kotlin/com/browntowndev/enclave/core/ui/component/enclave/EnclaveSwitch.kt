package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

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

@Composable
private fun EnclaveSwitchStates() {
    Column {
        EnclaveSwitch(checked = true, onCheckedChange = {})
        EnclaveSwitch(checked = false, onCheckedChange = {})
        EnclaveSwitch(checked = true, onCheckedChange = {}, enabled = false)
        EnclaveSwitch(checked = false, onCheckedChange = {}, enabled = false)
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSwitchTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveSwitchStates()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSwitchTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveSwitchStates()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSwitchNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveSwitchStates()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSwitchNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveSwitchStates()
    }
}

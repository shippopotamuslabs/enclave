package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Composable
fun ThemeFamilySelection(
    selectedFamily: ThemeFamilyUi,
    onThemeFamilyChange: (ThemeFamilyUi) -> Unit,
) {
    // Stratum-style full-width segmented control (ENC-430): the family
    // switch recomposes the whole tree from the persisted preference, so
    // no restart is needed when the selection changes.
    EnclaveSegmentedControl(
        options = listOf("Shippopotamus Material", "Neo-Brutalist"),
        selectedIndex =
            when (selectedFamily) {
                ThemeFamilyUi.Tonal -> 0
                ThemeFamilyUi.NeoBrutalist -> 1
            },
        onOptionSelected = { index ->
            onThemeFamilyChange(
                if (index == 0) ThemeFamilyUi.Tonal else ThemeFamilyUi.NeoBrutalist,
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

// ==================== PREVIEWS ====================

@Preview(showBackground = true, name = "Theme Picker - Tonal Light")
@Composable
fun PreviewThemePickerTonalLight() {
    EnclaveTheme(darkTheme = false, themeFamily = com.browntowndev.enclave.core.ui.theme.EnclaveThemeId.Tonal) {
        ThemeFamilySelection(selectedFamily = ThemeFamilyUi.Tonal, onThemeFamilyChange = {})
    }
}

@Preview(showBackground = true, name = "Theme Picker - Neo Dark")
@Composable
fun PreviewThemePickerNeoDark() {
    EnclaveTheme(darkTheme = true, themeFamily = com.browntowndev.enclave.core.ui.theme.EnclaveThemeId.NeoBrutalist) {
        ThemeFamilySelection(selectedFamily = ThemeFamilyUi.NeoBrutalist, onThemeFamilyChange = {})
    }
}

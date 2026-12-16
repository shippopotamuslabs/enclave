package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl

@Composable
fun ThemeSelection(
    selectedTheme: AppThemeUi,
    onThemeChange: (AppThemeUi) -> Unit,
) {
    // Appearance per UI_DESIGN_SPEC SS1.4: System / Light / Dark only. A
    // persisted legacy DYNAMIC value selects no segment (-1) until the
    // user picks one of the three spec modes.
    EnclaveSegmentedControl(
        options = listOf("System", "Light", "Dark"),
        selectedIndex =
            when (selectedTheme) {
                AppThemeUi.SYSTEM -> 0
                AppThemeUi.LIGHT -> 1
                AppThemeUi.DARK -> 2
                AppThemeUi.DYNAMIC -> -1
            },
        onOptionSelected = { index ->
            onThemeChange(
                when (index) {
                    0 -> AppThemeUi.SYSTEM
                    1 -> AppThemeUi.LIGHT
                    else -> AppThemeUi.DARK
                },
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

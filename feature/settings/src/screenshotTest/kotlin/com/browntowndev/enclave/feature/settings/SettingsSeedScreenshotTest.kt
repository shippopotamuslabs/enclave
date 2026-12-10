package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Seed goldens for :feature:settings — theme family selection leaf (ENC-447). */
@PreviewTest
@Preview(name = "SettingsSeed Tonal Light", showBackground = true)
@Composable
fun SettingsSeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SettingsSeedContent(family = ThemeFamilyUi.Tonal)
    }
}

@PreviewTest
@Preview(name = "SettingsSeed Tonal Dark", showBackground = true)
@Composable
fun SettingsSeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SettingsSeedContent(family = ThemeFamilyUi.Tonal)
    }
}

@PreviewTest
@Preview(name = "SettingsSeed Neo Light", showBackground = true)
@Composable
fun SettingsSeedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsSeedContent(family = ThemeFamilyUi.NeoBrutalist)
    }
}

@PreviewTest
@Preview(name = "SettingsSeed Neo Dark", showBackground = true)
@Composable
fun SettingsSeedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SettingsSeedContent(family = ThemeFamilyUi.NeoBrutalist)
    }
}

@Composable
private fun SettingsSeedContent(family: ThemeFamilyUi) {
    ThemeFamilySelection(selectedFamily = family, onThemeFamilyChange = {})
}

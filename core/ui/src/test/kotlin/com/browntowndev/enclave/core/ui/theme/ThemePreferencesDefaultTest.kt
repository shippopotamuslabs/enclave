package com.browntowndev.enclave.core.ui.theme

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ThemePreferencesDefaultTest {
    @Test
    fun freshInstallDefaultsToTonalSystem() {
        // ENC-430: the UI mirror defaults to Shippopotamus Material (Tonal);
        // an explicitly saved NeoBrutalist choice is untouched by the default.
        assertEquals(EnclaveThemeId.Tonal, ThemePreferences().family)
        assertEquals(EnclaveColorMode.System, ThemePreferences().colorMode)
        assertEquals(
            EnclaveThemeId.NeoBrutalist,
            ThemePreferences(family = EnclaveThemeId.NeoBrutalist).family,
        )
    }
}

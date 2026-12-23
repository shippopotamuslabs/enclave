package com.browntowndev.enclave.core.ui.theme

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ThemePreferencesDefaultTest {
    @Test
    fun freshInstallDefaultsToSystemColorMode() {
        // ENC-1050: the UI mirror carries only the color mode now; the
        // theme family was deleted (only Tonal remains).
        assertEquals(EnclaveColorMode.System, ThemePreferences().colorMode)
    }
}

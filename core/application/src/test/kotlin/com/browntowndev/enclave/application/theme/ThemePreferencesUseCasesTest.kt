package com.browntowndev.enclave.application.theme

import com.browntowndev.enclave.core.testing.theme.FakeThemePreferencesPort
import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemePreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ThemePreferencesUseCasesTest {
    @Test
    fun freshInstallDefaultsToSystem() {
        // ENC-430/ENC-1050: fresh installs default to System color mode;
        // the theme family no longer exists (only Tonal remains).
        assertEquals(ColorMode.System, ThemePreferences().colorMode)
    }

    @Test
    fun observeEmitsDefaults_thenWritesFlowThrough() =
        runTest {
            val fake = FakeThemePreferencesPort()
            val observe = ObserveThemePreferencesUseCase(fake)

            assertEquals(ThemePreferences(), observe().first())
            assertEquals(ColorMode.System, observe().first().colorMode)

            SetThemeColorModeUseCase(fake)(ColorMode.Dark)

            assertEquals(
                ThemePreferences(ColorMode.Dark),
                observe().first(),
            )
        }
}

package com.browntowndev.enclave.application.theme

import com.browntowndev.enclave.core.testing.theme.FakeThemePreferencesRepository
import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemeFamily
import com.browntowndev.enclave.domain.theme.ThemePreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ThemePreferencesUseCasesTest {
    @Test
    fun freshInstallDefaultsToTonalSystem() {
        // ENC-430: fresh installs default to Shippopotamus Material (Tonal).
        assertEquals(ThemeFamily.Tonal, ThemePreferences().family)
        assertEquals(ColorMode.System, ThemePreferences().colorMode)
    }

    @Test
    fun observeEmitsDefaults_thenWritesFlowThrough() =
        runTest {
            val fake = FakeThemePreferencesRepository()
            val observe = ObserveThemePreferencesUseCase(fake)

            assertEquals(ThemePreferences(), observe().first())
            assertEquals(ThemeFamily.Tonal, observe().first().family)

            SetThemeFamilyUseCase(fake)(ThemeFamily.Tonal)
            SetThemeColorModeUseCase(fake)(ColorMode.Dark)

            assertEquals(
                ThemePreferences(ThemeFamily.Tonal, ColorMode.Dark),
                observe().first(),
            )
        }

    @Test
    fun savedNeoBrutalistChoiceIsPreserved() =
        runTest {
            // Existing installs keep their persisted choice (ENC-430): a stored
            // NeoBrutalist family is never overridden by the new default.
            val fake =
                FakeThemePreferencesRepository(
                    ThemePreferences(ThemeFamily.NeoBrutalist, ColorMode.System),
                )
            val observe = ObserveThemePreferencesUseCase(fake)

            assertEquals(ThemeFamily.NeoBrutalist, observe().first().family)

            SetThemeFamilyUseCase(fake)(ThemeFamily.NeoBrutalist)

            assertEquals(ThemeFamily.NeoBrutalist, observe().first().family)
        }
}

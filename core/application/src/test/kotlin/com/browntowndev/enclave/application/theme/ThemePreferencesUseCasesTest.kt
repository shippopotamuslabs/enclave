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
    fun observeEmitsDefaults_thenWritesFlowThrough() =
        runTest {
            val fake = FakeThemePreferencesRepository()
            val observe = ObserveThemePreferencesUseCase(fake)

            assertEquals(ThemePreferences(), observe().first())

            SetThemeFamilyUseCase(fake)(ThemeFamily.Tonal)
            SetThemeColorModeUseCase(fake)(ColorMode.Dark)

            assertEquals(
                ThemePreferences(ThemeFamily.Tonal, ColorMode.Dark),
                observe().first(),
            )
        }
}

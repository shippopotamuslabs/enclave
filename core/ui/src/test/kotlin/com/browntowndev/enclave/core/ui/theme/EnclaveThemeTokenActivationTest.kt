package com.browntowndev.enclave.core.ui.theme

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Behaviour proof for ENC-417: the live Material (Tonal) spec exposes Gospel
 * token values through [EnclaveThemeAccessor] inside [EnclaveTheme], and
 * recomposing with the Neo spec restores the Neo values. Single @Test with
 * sequential recompositions (multi-method Compose classes wedge the JVM).
 * JUnit 5 via the post-ENC-456 Robolectric JUnit-platform extension plus the
 * rule-free v2 `runComposeUiTest` (no JUnit 4 rule/runner).
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class EnclaveThemeTokenActivationTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun tonalExposesGospelTokensAndNeoRestoresPeach(): TestResult =
        runComposeUiTest {
            var family by mutableStateOf(EnclaveThemeId.Tonal)
            var dark by mutableStateOf(true)
            var captured: EnclaveColors? = null

            setContent {
                EnclaveTheme(darkTheme = dark, themeFamily = family) {
                    val colors = EnclaveThemeAccessor.colors
                    SideEffect { captured = colors }
                    EnclavePrimaryButton(text = "Continue", onClick = {})
                }
            }

            onNodeWithText("Continue").assertIsDisplayed()
            assertEquals(ShippopotamusPalette.Accent, captured?.accent)
            assertEquals(ShippopotamusPalette.BgBase, captured?.surfaceBase)
            assertEquals(ShippopotamusPalette.Surface1, captured?.surfaceRaised)

            dark = false
            waitForIdle()
            assertEquals(ShippopotamusPaletteLight.Accent, captured?.accent)
            assertEquals(ShippopotamusPaletteLight.BgBase, captured?.surfaceBase)
            assertEquals(ShippopotamusPaletteLight.Surface1, captured?.surfaceRaised)
            onNodeWithText("Continue").assertIsDisplayed()

            family = EnclaveThemeId.NeoBrutalist
            waitForIdle()
            assertEquals(PurpleLightPrimary, captured?.accent)
            assertEquals(LightBackground, captured?.surfaceBase)
            assertEquals(NeoBrutalistSpec.resolve(dark = false).colors, captured)
        }
}

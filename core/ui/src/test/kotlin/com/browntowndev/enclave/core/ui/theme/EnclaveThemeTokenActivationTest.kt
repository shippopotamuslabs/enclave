package com.browntowndev.enclave.core.ui.theme

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Behaviour proof for ENC-417: the live Material (Tonal) spec exposes Gospel
 * token values through [EnclaveThemeAccessor] inside [EnclaveTheme], and
 * recomposing with the Neo spec restores the Neo values. Single @Test with
 * sequential recompositions (multi-method Compose classes wedge the JVM).
 */
@RunWith(RobolectricTestRunner::class)
@Tag("slow")
class EnclaveThemeTokenActivationTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun tonalExposesGospelTokensAndNeoRestoresPeach() {
        var family by mutableStateOf(EnclaveThemeId.Tonal)
        var dark by mutableStateOf(true)
        var captured: EnclaveColors? = null

        composeTestRule.setContent {
            EnclaveTheme(darkTheme = dark, themeFamily = family) {
                val colors = EnclaveThemeAccessor.colors
                SideEffect { captured = colors }
                EnclavePrimaryButton(text = "Continue", onClick = {})
            }
        }

        composeTestRule.onNodeWithText("Continue").assertIsDisplayed()
        assertEquals(ShippopotamusPalette.Accent, captured?.accent)
        assertEquals(ShippopotamusPalette.BgBase, captured?.surfaceBase)
        assertEquals(ShippopotamusPalette.Surface1, captured?.surfaceRaised)

        dark = false
        composeTestRule.waitForIdle()
        assertEquals(ShippopotamusPaletteLight.Accent, captured?.accent)
        assertEquals(ShippopotamusPaletteLight.BgBase, captured?.surfaceBase)
        assertEquals(ShippopotamusPaletteLight.Surface1, captured?.surfaceRaised)
        composeTestRule.onNodeWithText("Continue").assertIsDisplayed()

        family = EnclaveThemeId.NeoBrutalist
        composeTestRule.waitForIdle()
        assertEquals(PurpleLightPrimary, captured?.accent)
        assertEquals(LightBackground, captured?.surfaceBase)
        assertEquals(NeoBrutalistSpec.resolve(dark = false).colors, captured)
    }
}

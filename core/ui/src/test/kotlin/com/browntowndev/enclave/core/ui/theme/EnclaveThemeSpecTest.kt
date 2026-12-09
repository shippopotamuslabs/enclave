package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.pow

class EnclaveThemeSpecTest {
    @Test
    fun factory_resolvesRequestedFamilyAndDarkFlag() {
        val neoDark = EnclaveThemeSpecFactory.resolve(EnclaveThemeId.NeoBrutalist, dark = true)
        val tonalLight = EnclaveThemeSpecFactory.resolve(EnclaveThemeId.Tonal, dark = false)

        assertEquals(EnclaveThemeId.NeoBrutalist, neoDark.id)
        assertTrue(neoDark.dark)
        assertEquals(EnclaveThemeId.Tonal, tonalLight.id)
        assertFalse(tonalLight.dark)
    }

    @Test
    fun neo_usesHardShadowAndNeoGeometry_tonalDoesNot() {
        val neo = NeoBrutalistSpec.resolve(dark = true)
        val tonal = TonalSpec.resolve(dark = true)

        assertTrue(neo.elevations.useHardShadow)
        assertEquals(EnclaveNeoTokens.cornerRadius, neo.shapes.panelCorner)
        assertEquals(EnclaveNeoTokens.borderWidth, neo.shapes.borderWidth)
        assertFalse(tonal.elevations.useHardShadow)
        assertEquals(0.dp, tonal.elevations.buttonShadowOffset)
        assertEquals(12.dp, tonal.shapes.panelCorner)
        assertEquals(1.dp, tonal.shapes.borderWidth)
    }

    @Test
    fun neoDark_keepsPeachAccent_tonalUsesGospelTokens() {
        assertEquals(PeachAccent, NeoBrutalistSpec.resolve(dark = true).colors.accent)
        assertEquals(ShippopotamusPaletteLight.Accent, TonalSpec.resolve(dark = false).colors.accent)
        assertEquals(ShippopotamusPalette.Accent, TonalSpec.resolve(dark = true).colors.accent)
    }

    @Test
    fun tonalDark_allRolesPointAtGospelDarkTokens() {
        val colors = TonalSpec.resolve(dark = true).colors
        assertEquals(ShippopotamusPalette.BgBase, colors.onAccent)
        assertEquals(ShippopotamusPalette.AccentDeep, colors.accentMuted)
        assertEquals(ShippopotamusPalette.BgBase, colors.surfaceBase)
        assertEquals(ShippopotamusPalette.Surface1, colors.surfaceRaised)
        assertEquals(ShippopotamusPalette.BgSubtle, colors.surfaceSunken)
        assertEquals(ShippopotamusPalette.BorderStrong, colors.borderStrong)
        assertEquals(ShippopotamusPalette.BorderDefault, colors.borderSubtle)
        assertEquals(ShippopotamusPalette.TextPrimary, colors.textPrimary)
        assertEquals(ShippopotamusPalette.TextSecondary, colors.textMuted)
        assertEquals(ShippopotamusPalette.Danger, colors.error)
        assertEquals(ShippopotamusPalette.BgBase, colors.onError)
    }

    @Test
    fun tonalLight_allRolesPointAtGospelLightTokens() {
        val colors = TonalSpec.resolve(dark = false).colors
        assertEquals(ShippopotamusPaletteLight.Surface1, colors.onAccent)
        // F4: light accentMuted pairs with onTertiary textPrimary (#1B1C22) via
        // Theme.kt; AccentBorderSubtle (#7A7CFF, ~4.98:1) replaces AccentDeep (~1.67:1).
        assertEquals(ShippopotamusPaletteLight.AccentBorderSubtle, colors.accentMuted)
        assertEquals(ShippopotamusPaletteLight.BgBase, colors.surfaceBase)
        assertEquals(ShippopotamusPaletteLight.Surface1, colors.surfaceRaised)
        assertEquals(ShippopotamusPaletteLight.BgSubtle, colors.surfaceSunken)
        assertEquals(ShippopotamusPaletteLight.BorderStrong, colors.borderStrong)
        assertEquals(ShippopotamusPaletteLight.BorderDefault, colors.borderSubtle)
        assertEquals(ShippopotamusPaletteLight.TextPrimary, colors.textPrimary)
        assertEquals(ShippopotamusPaletteLight.TextSecondary, colors.textMuted)
        assertEquals(ShippopotamusPaletteLight.Danger, colors.error)
        assertEquals(ShippopotamusPaletteLight.Surface1, colors.onError)
    }

    @Test
    fun glass_tonalEnabledWithTranslucentTint_neoDisabled() {
        val tonalDark = TonalSpec.resolve(dark = true)
        val tonalLight = TonalSpec.resolve(dark = false)
        val neoDark = NeoBrutalistSpec.resolve(dark = true)
        val neoLight = NeoBrutalistSpec.resolve(dark = false)

        assertTrue(tonalDark.glass.enabled)
        assertTrue(tonalLight.glass.enabled)
        assertTrue(tonalDark.glass.tint.alpha < 1f)
        assertTrue(tonalLight.glass.tint.alpha < 1f)
        assertTrue(tonalDark.glass.blurRadius > 0.dp)
        assertFalse(neoDark.glass.enabled)
        assertFalse(neoLight.glass.enabled)
        assertEquals(0.dp, neoDark.glass.blurRadius)
    }

    @Test
    fun tonal_accentMutedVsTextPrimary_meetsWcag45InDarkAndLight() {
        val dark = TonalSpec.resolve(dark = true).colors
        val light = TonalSpec.resolve(dark = false).colors

        val darkRatio = wcagContrastRatio(dark.accentMuted, dark.textPrimary)
        val lightRatio = wcagContrastRatio(light.accentMuted, light.textPrimary)

        assertTrue(darkRatio >= 4.5, "Tonal dark accentMuted vs textPrimary was $darkRatio:1")
        assertTrue(lightRatio >= 4.5, "Tonal light accentMuted vs textPrimary was $lightRatio:1")
    }

    private fun wcagContrastRatio(
        first: Color,
        second: Color,
    ): Double {
        val lighter = maxOf(wcagRelativeLuminance(first), wcagRelativeLuminance(second))
        val darker = minOf(wcagRelativeLuminance(first), wcagRelativeLuminance(second))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun wcagRelativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double =
            if (channel <= 0.03928f) {
                channel / 12.92
            } else {
                ((channel + 0.055) / 1.055).pow(2.4)
            }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }

    @Test
    fun colorMode_resolvesDarkFromSystemOnlyInSystemMode() {
        assertTrue(EnclaveColorMode.System.resolveDark(isSystemDark = true))
        assertFalse(EnclaveColorMode.System.resolveDark(isSystemDark = false))
        assertTrue(EnclaveColorMode.Dark.resolveDark(isSystemDark = false))
        assertFalse(EnclaveColorMode.Light.resolveDark(isSystemDark = true))
    }
}

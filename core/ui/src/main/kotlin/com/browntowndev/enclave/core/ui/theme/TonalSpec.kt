package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Material 3 tonal family: rounded geometry, thin borders, no hard shadow. */
object TonalSpec {
    fun resolve(dark: Boolean): EnclaveThemeSpec = if (dark) darkSpec() else lightSpec()

    private fun darkSpec(): EnclaveThemeSpec =
        EnclaveThemeSpec(
            id = EnclaveThemeId.Tonal,
            dark = true,
            colors = EnclaveColors(
                accent = ShippopotamusPalette.Accent,
                onAccent = ShippopotamusPalette.OnAccent,
                accentMuted = ShippopotamusPalette.AccentMuted,
                surfaceBase = ShippopotamusPalette.BgBase,
                surfaceRaised = ShippopotamusPalette.Surface1,
                surfaceSunken = ShippopotamusPalette.BgSubtle,
                borderStrong = ShippopotamusPalette.BorderStrong,
                borderSubtle = ShippopotamusPalette.BorderDefault,
                textPrimary = ShippopotamusPalette.TextPrimary,
                textMuted = ShippopotamusPalette.TextSecondary,
                error = ShippopotamusPalette.Error,
                onError = ShippopotamusPalette.OnError,
            ),
            shapes = tonalShapes(),
            elevations = EnclaveElevations(
                cardShadowOffset = 0.dp,
                buttonShadowOffset = 0.dp,
                useHardShadow = false,
                hardShadowColor = Color.Transparent,
            ),
            glass = tonalGlass(dark = true),
        )

    private fun lightSpec(): EnclaveThemeSpec =
        EnclaveThemeSpec(
            id = EnclaveThemeId.Tonal,
            dark = false,
            colors = EnclaveColors(
                accent = ShippopotamusPaletteLight.Accent,
                onAccent = ShippopotamusPaletteLight.OnAccent,
                accentMuted = ShippopotamusPaletteLight.AccentMuted,
                surfaceBase = ShippopotamusPaletteLight.BgBase,
                surfaceRaised = ShippopotamusPaletteLight.Surface1,
                surfaceSunken = ShippopotamusPaletteLight.BgSubtle,
                borderStrong = ShippopotamusPaletteLight.BorderStrong,
                borderSubtle = ShippopotamusPaletteLight.BorderDefault,
                textPrimary = ShippopotamusPaletteLight.TextPrimary,
                textMuted = ShippopotamusPaletteLight.TextSecondary,
                error = ShippopotamusPaletteLight.Error,
                onError = ShippopotamusPaletteLight.OnError,
            ),
            shapes = tonalShapes(),
            elevations = EnclaveElevations(
                cardShadowOffset = 0.dp,
                buttonShadowOffset = 0.dp,
                useHardShadow = false,
                hardShadowColor = Color.Transparent,
            ),
            glass = tonalGlass(dark = false),
        )
}

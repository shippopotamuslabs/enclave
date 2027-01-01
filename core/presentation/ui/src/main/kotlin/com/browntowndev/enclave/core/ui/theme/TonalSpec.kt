package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Material 3 tonal family: rounded geometry, thin borders, no hard shadow.
 * Material palette per Contract Waiver (Sean, 2026-12-08, ENC-416; see ShippopotamusTokens header).
 *
 * Spec-role mapping lives here, not in the palettes: content on accent is
 * bg-base ink on dark / white surface on light, error fills use Danger, and
 * accentMuted is AccentDeep on dark but AccentBorderSubtle (#7A7CFF) on light
 * — against onTertiary textPrimary (#1B1C22) that pairing is ~4.98:1, where
 * AccentDeep (#2F31A0) was ~1.67:1 (ENC-417 Chomp round 1, F4).
 */
object TonalSpec {
    fun resolve(dark: Boolean): EnclaveThemeSpec = spec(dark, colors(dark))

    private fun spec(
        dark: Boolean,
        colors: EnclaveColors,
    ): EnclaveThemeSpec =
        EnclaveThemeSpec(
            dark = dark,
            colors = colors,
            shapes = tonalShapes(),
            elevations = EnclaveElevations(
                cardShadowOffset = 0.dp,
                buttonShadowOffset = 0.dp,
                userBubbleShadowOffset = 6.dp,
                useHardShadow = false,
                hardShadowColor = Color.Transparent,
            ),
            glass = tonalGlass(colors),
            typography = tonalTypography(),
            surfacePolicy = tonalSurfacePolicy(),
            screenHorizontalPadding = 20.dp,
            iconTileSize = 40.dp,
        )

    private fun colors(dark: Boolean): EnclaveColors =
        if (dark) {
            EnclaveColors(
                accent = ShippopotamusPalette.Accent,
                onAccent = ShippopotamusPalette.BgBase,
                // Dark accentMuted mapping: AccentDeep vs textPrimary 7.56:1,
                // pinned by EnclaveThemeSpecTest.tonal_accentMutedVsTextPrimary_meetsWcag45InDarkAndLight.
                accentMuted = ShippopotamusPalette.AccentDeep,
                accentGradientStart = ShippopotamusPalette.AccentGradientStart,
                accentGradientEnd = ShippopotamusPalette.AccentGradientEnd,
                surfaceBase = ShippopotamusPalette.BgBase,
                surfaceRaised = ShippopotamusPalette.Surface1,
                surfaceSunken = ShippopotamusPalette.BgSubtle,
                borderStrong = ShippopotamusPalette.BorderStrong,
                borderSubtle = ShippopotamusPalette.BorderDefault,
                textPrimary = ShippopotamusPalette.TextPrimary,
                textMuted = ShippopotamusPalette.TextSecondary,
                error = ShippopotamusPalette.Danger,
                onError = ShippopotamusPalette.BgBase,
                success = ShippopotamusPalette.Success,
                warning = ShippopotamusPalette.Warning,
                mediaStage = Color.Black,
                onMedia = Color.White,
            )
        } else {
            EnclaveColors(
                accent = ShippopotamusPaletteLight.Accent,
                onAccent = ShippopotamusPaletteLight.Surface1,
                // Light accentMuted mapping: AccentBorderSubtle (#7A7CFF) vs
                // textPrimary 4.98:1 (dark 7.56:1), pinned by
                // EnclaveThemeSpecTest.tonal_accentMutedVsTextPrimary_meetsWcag45InDarkAndLight.
                accentMuted = ShippopotamusPaletteLight.AccentBorderSubtle,
                accentGradientStart = ShippopotamusPaletteLight.AccentGradientStart,
                accentGradientEnd = ShippopotamusPaletteLight.AccentGradientEnd,
                surfaceBase = ShippopotamusPaletteLight.BgBase,
                surfaceRaised = ShippopotamusPaletteLight.Surface1,
                surfaceSunken = ShippopotamusPaletteLight.BgSubtle,
                borderStrong = ShippopotamusPaletteLight.BorderStrong,
                borderSubtle = ShippopotamusPaletteLight.BorderDefault,
                textPrimary = ShippopotamusPaletteLight.TextPrimary,
                textMuted = ShippopotamusPaletteLight.TextSecondary,
                error = ShippopotamusPaletteLight.Danger,
                onError = ShippopotamusPaletteLight.Surface1,
                success = ShippopotamusPaletteLight.Success,
                warning = ShippopotamusPaletteLight.Warning,
                mediaStage = Color.Black,
                onMedia = Color.White,
            )
        }
}

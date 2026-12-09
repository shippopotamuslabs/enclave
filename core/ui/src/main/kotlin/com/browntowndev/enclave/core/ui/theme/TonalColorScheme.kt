package com.browntowndev.enclave.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

/**
 * Complete Material 3 [ColorScheme] for the Tonal (Material) family (ENC-37,
 * UI_DESIGN_SPEC §1.4.1), derived solely from the Gospel palettes
 * ([ShippopotamusPalette] / [ShippopotamusPaletteLight]). Every builder role is
 * set explicitly — no role falls through to the M3 baseline default in
 * non-dynamic mode. The neutral [TonalSpec] keeps the family-shared roles;
 * the Material-only roles live here at the `Theme.kt` bridge, per §1.4.1.
 *
 * Derivation notes (all values are Gospel tokens; no new hex):
 * - Surfaces follow the Gospel ramps: dark climbs BgBase → BgSubtle → Surface1
 *   → Surface2 → Surface3 across Lowest…Highest; light descends Surface1 (white)
 *   → BgBase → Surface2 → BgSubtle → BorderSubtle (PALETTE-LIGHT elevation: raised
 *   is brighter, containers darken as they climb, the inverse of dark).
 * - `surface`/`background` preserve the historical spec mapping (Surface1/BgBase)
 *   in both modes so existing spec-driven rendering is unchanged.
 * - Primary containers use the Gospel alpha token AccentMutedBg; content pairs
 *   Accent on dark (4.77:1 over the composite) and AccentDeep on light (7.88:1,
 *   per PALETTE-LIGHT: pair muted-bg with accent-deep, never accent-base).
 * - Tertiary keeps the ENC-417 bridge mapping (`accentMuted`: AccentDeep dark /
 *   AccentBorderSubtle light) with `onTertiary` = TextPrimary, the F4 pin held
 *   by `EnclaveThemeSpecTest.tonal_accentMutedVsTextPrimary_meetsWcag45InDarkAndLight`.
 * - Borders: `outline` = BorderStrong, `outlineVariant` = BorderDefault (the
 *   PALETTE border-default value; today's `borderSubtle` spec-role value) —
 *   strong ≠ variant in both modes.
 * - Fixed roles pair each palette's own accent steps; where the Gospel defines
 *   no muted on-fixed step, the FixedVariant content reuses the pinned onFixed
 *   color instead of inventing a sub-AA tint.
 * - Inverse roles swap polarity (TextPrimary surface with BgBase content on
 *   dark; TextPrimary ink surface with BgBase content on light); inversePrimary
 *   is the dark accent step readable on that inverse surface (7.56:1 dark /
 *   4.98:1 light, same pins as tertiary).
 * - `scrim` = BgScrim, `surfaceTint` = Accent (primary-tint elevation, dark and
 *   light per PALETTE-LIGHT), error containers stay neutral ramp steps with
 *   Danger content (5.48:1 dark / 4.83:1 light).
 */
object TonalColorScheme {
    fun resolve(dark: Boolean): ColorScheme = if (dark) darkScheme() else lightScheme()

    private fun darkScheme(): ColorScheme =
        darkColorScheme(
            primary = ShippopotamusPalette.Accent,
            onPrimary = ShippopotamusPalette.BgBase,
            primaryContainer = ShippopotamusPalette.AccentMutedBg,
            onPrimaryContainer = ShippopotamusPalette.Accent,
            inversePrimary = ShippopotamusPalette.AccentDeep,
            secondary = ShippopotamusPalette.Surface3,
            onSecondary = ShippopotamusPalette.TextPrimary,
            secondaryContainer = ShippopotamusPalette.Surface2,
            onSecondaryContainer = ShippopotamusPalette.TextPrimary,
            tertiary = ShippopotamusPalette.AccentDeep,
            onTertiary = ShippopotamusPalette.TextPrimary,
            tertiaryContainer = ShippopotamusPalette.AccentActive,
            onTertiaryContainer = ShippopotamusPalette.TextPrimary,
            background = ShippopotamusPalette.BgBase,
            onBackground = ShippopotamusPalette.TextPrimary,
            surface = ShippopotamusPalette.Surface1,
            onSurface = ShippopotamusPalette.TextPrimary,
            surfaceVariant = ShippopotamusPalette.BgSubtle,
            onSurfaceVariant = ShippopotamusPalette.TextSecondary,
            surfaceTint = ShippopotamusPalette.Accent,
            inverseSurface = ShippopotamusPalette.TextPrimary,
            inverseOnSurface = ShippopotamusPalette.BgBase,
            error = ShippopotamusPalette.Danger,
            onError = ShippopotamusPalette.BgBase,
            errorContainer = ShippopotamusPalette.Surface2,
            onErrorContainer = ShippopotamusPalette.Danger,
            outline = ShippopotamusPalette.BorderStrong,
            outlineVariant = ShippopotamusPalette.BorderDefault,
            scrim = ShippopotamusPalette.BgScrim,
            surfaceBright = ShippopotamusPalette.Surface3,
            surfaceDim = ShippopotamusPalette.BgBase,
            surfaceContainer = ShippopotamusPalette.Surface1,
            surfaceContainerHigh = ShippopotamusPalette.Surface2,
            surfaceContainerHighest = ShippopotamusPalette.Surface3,
            surfaceContainerLow = ShippopotamusPalette.BgSubtle,
            surfaceContainerLowest = ShippopotamusPalette.BgBase,
            primaryFixed = ShippopotamusPalette.Accent,
            primaryFixedDim = ShippopotamusPalette.AccentActive,
            onPrimaryFixed = ShippopotamusPalette.BgBase,
            onPrimaryFixedVariant = ShippopotamusPalette.BgBase,
            secondaryFixed = ShippopotamusPalette.Surface2,
            secondaryFixedDim = ShippopotamusPalette.Surface1,
            onSecondaryFixed = ShippopotamusPalette.TextPrimary,
            onSecondaryFixedVariant = ShippopotamusPalette.TextPrimary,
            tertiaryFixed = ShippopotamusPalette.AccentDeep,
            tertiaryFixedDim = ShippopotamusPalette.AccentBorderSubtle,
            onTertiaryFixed = ShippopotamusPalette.TextPrimary,
            onTertiaryFixedVariant = ShippopotamusPalette.TextPrimary,
        )

    private fun lightScheme(): ColorScheme =
        lightColorScheme(
            primary = ShippopotamusPaletteLight.Accent,
            onPrimary = ShippopotamusPaletteLight.Surface1,
            primaryContainer = ShippopotamusPaletteLight.AccentMutedBg,
            onPrimaryContainer = ShippopotamusPaletteLight.AccentDeep,
            inversePrimary = ShippopotamusPaletteLight.AccentBorderSubtle,
            secondary = ShippopotamusPaletteLight.TextSecondary,
            onSecondary = ShippopotamusPaletteLight.Surface1,
            secondaryContainer = ShippopotamusPaletteLight.BgSubtle,
            onSecondaryContainer = ShippopotamusPaletteLight.TextPrimary,
            tertiary = ShippopotamusPaletteLight.AccentBorderSubtle,
            onTertiary = ShippopotamusPaletteLight.TextPrimary,
            tertiaryContainer = ShippopotamusPaletteLight.Accent,
            onTertiaryContainer = ShippopotamusPaletteLight.Surface1,
            background = ShippopotamusPaletteLight.BgBase,
            onBackground = ShippopotamusPaletteLight.TextPrimary,
            surface = ShippopotamusPaletteLight.Surface1,
            onSurface = ShippopotamusPaletteLight.TextPrimary,
            surfaceVariant = ShippopotamusPaletteLight.BgSubtle,
            onSurfaceVariant = ShippopotamusPaletteLight.TextSecondary,
            surfaceTint = ShippopotamusPaletteLight.Accent,
            inverseSurface = ShippopotamusPaletteLight.TextPrimary,
            inverseOnSurface = ShippopotamusPaletteLight.BgBase,
            error = ShippopotamusPaletteLight.Danger,
            onError = ShippopotamusPaletteLight.Surface1,
            errorContainer = ShippopotamusPaletteLight.BgSubtle,
            onErrorContainer = ShippopotamusPaletteLight.Danger,
            outline = ShippopotamusPaletteLight.BorderStrong,
            outlineVariant = ShippopotamusPaletteLight.BorderDefault,
            scrim = ShippopotamusPaletteLight.BgScrim,
            surfaceBright = ShippopotamusPaletteLight.Surface1,
            surfaceDim = ShippopotamusPaletteLight.BgSubtle,
            surfaceContainer = ShippopotamusPaletteLight.Surface2,
            surfaceContainerHigh = ShippopotamusPaletteLight.BgSubtle,
            surfaceContainerHighest = ShippopotamusPaletteLight.BorderSubtle,
            surfaceContainerLow = ShippopotamusPaletteLight.BgBase,
            surfaceContainerLowest = ShippopotamusPaletteLight.Surface1,
            primaryFixed = ShippopotamusPaletteLight.Accent,
            primaryFixedDim = ShippopotamusPaletteLight.AccentHover,
            onPrimaryFixed = ShippopotamusPaletteLight.Surface1,
            onPrimaryFixedVariant = ShippopotamusPaletteLight.Surface1,
            secondaryFixed = ShippopotamusPaletteLight.BgSubtle,
            secondaryFixedDim = ShippopotamusPaletteLight.BgBase,
            onSecondaryFixed = ShippopotamusPaletteLight.TextPrimary,
            onSecondaryFixedVariant = ShippopotamusPaletteLight.TextPrimary,
            tertiaryFixed = ShippopotamusPaletteLight.AccentBorderSubtle,
            tertiaryFixedDim = ShippopotamusPaletteLight.Accent,
            onTertiaryFixed = ShippopotamusPaletteLight.TextPrimary,
            onTertiaryFixedVariant = ShippopotamusPaletteLight.TextPrimary,
        )
}

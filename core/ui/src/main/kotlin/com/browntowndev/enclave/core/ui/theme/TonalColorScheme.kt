package com.browntowndev.enclave.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

/**
 * Complete Material 3 [ColorScheme] for the Tonal (Material) family (ENC-37,
 * UI_DESIGN_SPEC §1.4.1). Every builder role is set explicitly — no role falls
 * through to the M3 baseline default in non-dynamic mode.
 *
 * Two sources, one definition each: shared roles are read from the resolved
 * spec's `EnclaveColors` ([EnclaveThemeSpec.colors], mapped once by
 * [TonalSpec]) — accent, onAccent, accentMuted, textPrimary, textMuted,
 * surfaceBase/Raised/Sunken, error, onError and the border roles. Palette
 * tokens are used ONLY for Material-only roles that have no spec role:
 * containers, inverse roles, scrim, the `*Fixed`/`*FixedDim` backgrounds and
 * the surfaceContainer tiers. This file no longer re-derives the shared roles
 * from the palettes, so spec and scheme cannot drift.
 *
 * Derivation notes (all values are Gospel tokens; no new hex):
 * - Surfaces follow the Gospel ramps: dark climbs BgBase → BgSubtle → Surface1
 *   → Surface2 → Surface3 across Lowest…Highest; light descends Surface1 (white)
 *   → BgBase → Surface2 → BgSubtle → BorderSubtle (PALETTE-LIGHT elevation: raised
 *   is brighter, containers darken as they climb, the inverse of dark).
 * - `surface`/`background` preserve the historical spec mapping
 *   (surfaceRaised/surfaceBase) in both modes so existing spec-driven rendering
 *   is unchanged.
 * - Primary containers use the Gospel alpha token AccentMutedBg (palette-only
 *   container role); content pairs Accent on dark (4.77:1 over the composite)
 *   and AccentDeep on light (7.88:1, per PALETTE-LIGHT: pair muted-bg with
 *   accent-deep, never accent-base).
 * - Tertiary is `spec.colors.accentMuted` (AccentDeep dark /
 *   AccentBorderSubtle light) with `onTertiary` = `spec.colors.textPrimary` —
 *   the F4 pin, now derived from the spec at this single site and held by
 *   `EnclaveThemeSpecTest.tonal_accentMutedVsTextPrimary_meetsWcag45InDarkAndLight`.
 * - Borders: `outline` = `spec.colors.borderStrong`, `outlineVariant` =
 *   `spec.colors.borderSubtle` (the PALETTE border-default value) — strong ≠
 *   variant in both modes.
 * - Fixed roles: backgrounds stay palette accent steps. Content pairs are
 *   re-paired so every onFixed/Fixed and onFixedVariant/FixedDim pair
 *   (primary/secondary/tertiary, both modes) meets 4.5:1, pinned by
 *   `EnclaveThemeSpecTest.tonalScheme_fixedPairs_meetWcag45BothModes`:
 *   dark primaryFixedDim (AccentActive) pairs its Variant content with
 *   textPrimary (4.60:1) instead of onAccent ink (3.62:1), while onPrimaryFixed
 *   keeps onAccent on primaryFixed (5.66:1); light tertiaryFixedDim (Accent)
 *   pairs its Variant content with onAccent (Surface1 white, 5.38:1) instead
 *   of textPrimary (3.16:1), while onTertiaryFixed keeps textPrimary on
 *   tertiaryFixed (4.98:1).
 * - Inverse roles swap polarity (TextPrimary surface with BgBase content on
 *   dark; TextPrimary ink surface with BgBase content on light); inversePrimary
 *   is the dark accent step readable on that inverse surface (7.56:1 dark /
 *   4.98:1 light, same pins as tertiary).
 * - `scrim` = BgScrim, `surfaceTint` = `spec.colors.accent` (primary-tint
 *   elevation, dark and light per PALETTE-LIGHT), error containers stay neutral
 *   ramp steps with Danger content (5.48:1 dark / 4.83:1 light).
 */
object TonalColorScheme {
    fun resolve(spec: EnclaveThemeSpec): ColorScheme = if (spec.dark) darkScheme(spec.colors) else lightScheme(spec.colors)

    private fun darkScheme(colors: EnclaveColors): ColorScheme =
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = ShippopotamusPalette.AccentMutedBg,
            onPrimaryContainer = ShippopotamusPalette.Accent,
            inversePrimary = ShippopotamusPalette.AccentDeep,
            secondary = ShippopotamusPalette.Surface3,
            onSecondary = colors.textPrimary,
            secondaryContainer = ShippopotamusPalette.Surface2,
            onSecondaryContainer = colors.textPrimary,
            tertiary = colors.accentMuted,
            onTertiary = colors.textPrimary,
            tertiaryContainer = ShippopotamusPalette.AccentActive,
            onTertiaryContainer = colors.textPrimary,
            background = colors.surfaceBase,
            onBackground = colors.textPrimary,
            surface = colors.surfaceRaised,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceSunken,
            onSurfaceVariant = colors.textMuted,
            surfaceTint = colors.accent,
            inverseSurface = ShippopotamusPalette.TextPrimary,
            inverseOnSurface = ShippopotamusPalette.BgBase,
            error = colors.error,
            onError = colors.onError,
            errorContainer = ShippopotamusPalette.Surface2,
            onErrorContainer = colors.error,
            outline = colors.borderStrong,
            outlineVariant = colors.borderSubtle,
            scrim = ShippopotamusPalette.BgScrim,
            surfaceBright = ShippopotamusPalette.Surface3,
            surfaceDim = colors.surfaceBase,
            surfaceContainer = ShippopotamusPalette.Surface1,
            surfaceContainerHigh = ShippopotamusPalette.Surface2,
            surfaceContainerHighest = ShippopotamusPalette.Surface3,
            surfaceContainerLow = ShippopotamusPalette.BgSubtle,
            surfaceContainerLowest = ShippopotamusPalette.BgBase,
            primaryFixed = ShippopotamusPalette.Accent,
            primaryFixedDim = ShippopotamusPalette.AccentActive,
            onPrimaryFixed = colors.onAccent,
            onPrimaryFixedVariant = colors.textPrimary,
            secondaryFixed = ShippopotamusPalette.Surface2,
            secondaryFixedDim = ShippopotamusPalette.Surface1,
            onSecondaryFixed = colors.textPrimary,
            onSecondaryFixedVariant = colors.textPrimary,
            tertiaryFixed = ShippopotamusPalette.AccentDeep,
            tertiaryFixedDim = ShippopotamusPalette.AccentBorderSubtle,
            onTertiaryFixed = colors.textPrimary,
            onTertiaryFixedVariant = colors.textPrimary,
        )

    private fun lightScheme(colors: EnclaveColors): ColorScheme =
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = ShippopotamusPaletteLight.AccentMutedBg,
            onPrimaryContainer = ShippopotamusPaletteLight.AccentDeep,
            inversePrimary = ShippopotamusPaletteLight.AccentBorderSubtle,
            secondary = colors.textMuted,
            onSecondary = colors.onAccent,
            secondaryContainer = ShippopotamusPaletteLight.BgSubtle,
            onSecondaryContainer = colors.textPrimary,
            tertiary = colors.accentMuted,
            onTertiary = colors.textPrimary,
            tertiaryContainer = ShippopotamusPaletteLight.Accent,
            onTertiaryContainer = colors.onAccent,
            background = colors.surfaceBase,
            onBackground = colors.textPrimary,
            surface = colors.surfaceRaised,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceSunken,
            onSurfaceVariant = colors.textMuted,
            surfaceTint = colors.accent,
            inverseSurface = ShippopotamusPaletteLight.TextPrimary,
            inverseOnSurface = ShippopotamusPaletteLight.BgBase,
            error = colors.error,
            onError = colors.onError,
            errorContainer = ShippopotamusPaletteLight.BgSubtle,
            onErrorContainer = colors.error,
            outline = colors.borderStrong,
            outlineVariant = colors.borderSubtle,
            scrim = ShippopotamusPaletteLight.BgScrim,
            surfaceBright = ShippopotamusPaletteLight.Surface1,
            surfaceDim = colors.surfaceSunken,
            surfaceContainer = ShippopotamusPaletteLight.Surface2,
            surfaceContainerHigh = ShippopotamusPaletteLight.BgSubtle,
            surfaceContainerHighest = ShippopotamusPaletteLight.BorderSubtle,
            surfaceContainerLow = ShippopotamusPaletteLight.BgBase,
            surfaceContainerLowest = ShippopotamusPaletteLight.Surface1,
            primaryFixed = ShippopotamusPaletteLight.Accent,
            primaryFixedDim = ShippopotamusPaletteLight.AccentHover,
            onPrimaryFixed = colors.onAccent,
            onPrimaryFixedVariant = colors.onAccent,
            secondaryFixed = ShippopotamusPaletteLight.BgSubtle,
            secondaryFixedDim = ShippopotamusPaletteLight.BgBase,
            onSecondaryFixed = colors.textPrimary,
            onSecondaryFixedVariant = colors.textPrimary,
            tertiaryFixed = ShippopotamusPaletteLight.AccentBorderSubtle,
            tertiaryFixedDim = ShippopotamusPaletteLight.Accent,
            onTertiaryFixed = colors.textPrimary,
            onTertiaryFixedVariant = colors.onAccent,
        )
}

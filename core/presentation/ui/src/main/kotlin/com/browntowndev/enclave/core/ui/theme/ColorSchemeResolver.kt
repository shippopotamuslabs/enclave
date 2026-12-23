package com.browntowndev.enclave.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

/**
 * Non-composable dispatch from a resolved [EnclaveThemeSpec] to its Material 3
 * [ColorScheme] (ENC-37). The spec already carries its family
 * ([EnclaveThemeSpec.id], resolved by [EnclaveThemeSpecFactory]), so the
 * composable bridge in `Theme.kt` holds no family `when`; the dynamic-color
 * override stays in the composable because it needs `LocalContext`.
 *
 * The Neo mapping below is the former inline `Theme.kt` dark/light pair shared
 * verbatim over the mode-default scheme; the Tonal branch delegates to
 * [TonalColorScheme.resolve].
 *
 * F4 (Chomp round 3): `onTertiary` is pinned to `spec.colors.textPrimary` in
 * the Neo branches. The Tonal light pairing — accentMuted AccentBorderSubtle
 * (#7A7CFF) against textPrimary (#1B1C22), about 4.98:1 — and the Tonal dark
 * pairing are pinned by
 * `EnclaveThemeSpecTest.tonal_accentMutedVsTextPrimary_meetsWcag45InDarkAndLight`
 * and derived from the spec inside [TonalColorScheme].
 */
object ColorSchemeResolver {
    fun resolve(spec: EnclaveThemeSpec): ColorScheme =
        when (spec.id) {
            EnclaveThemeId.Tonal -> TonalColorScheme.resolve(spec)
            EnclaveThemeId.NeoBrutalist -> neoColorScheme(spec, spec.dark)
        }

    private fun neoColorScheme(
        spec: EnclaveThemeSpec,
        dark: Boolean,
    ): ColorScheme {
        val colors = spec.colors
        val modeDefaults = if (dark) darkColorScheme() else lightColorScheme()
        return modeDefaults.copy(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = colors.surfaceSunken,
            onPrimaryContainer = colors.accent,
            secondary = colors.textMuted,
            onSecondary = colors.textPrimary,
            tertiary = colors.accentMuted,
            // F4 pin: onTertiary is textPrimary in both modes; Tonal light
            // pairs AccentBorderSubtle with it (see bridge note above).
            onTertiary = colors.textPrimary,
            background = colors.surfaceBase,
            onBackground = colors.textPrimary,
            surface = colors.surfaceRaised,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceSunken,
            onSurfaceVariant = colors.textMuted,
            outline = colors.borderSubtle,
            outlineVariant = colors.borderStrong,
            error = colors.error,
            onError = colors.onError,
            // Both factories default surfaceTint to the passed primary; pin it
            // explicitly so copy() keeps that tracking after overriding primary.
            surfaceTint = colors.accent,
        )
    }
}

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
 * The Neo dark/light mappings below are the former inline `Theme.kt` blocks
 * moved verbatim (identical values); the Tonal branch delegates to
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
            EnclaveThemeId.NeoBrutalist -> if (spec.dark) neoDarkScheme(spec) else neoLightScheme(spec)
        }

    private fun neoDarkScheme(spec: EnclaveThemeSpec): ColorScheme =
        darkColorScheme(
            primary = spec.colors.accent,
            onPrimary = spec.colors.onAccent,
            primaryContainer = spec.colors.surfaceSunken,
            onPrimaryContainer = spec.colors.accent,
            secondary = spec.colors.textMuted,
            onSecondary = spec.colors.textPrimary,
            tertiary = spec.colors.accentMuted,
            onTertiary = spec.colors.textPrimary,
            background = spec.colors.surfaceBase,
            onBackground = spec.colors.textPrimary,
            surface = spec.colors.surfaceRaised,
            onSurface = spec.colors.textPrimary,
            surfaceVariant = spec.colors.surfaceSunken,
            onSurfaceVariant = spec.colors.textMuted,
            outline = spec.colors.borderSubtle,
            outlineVariant = spec.colors.borderStrong,
            error = spec.colors.error,
            onError = spec.colors.onError,
        )

    private fun neoLightScheme(spec: EnclaveThemeSpec): ColorScheme =
        lightColorScheme(
            primary = spec.colors.accent,
            onPrimary = spec.colors.onAccent,
            primaryContainer = spec.colors.surfaceSunken,
            onPrimaryContainer = spec.colors.accent,
            secondary = spec.colors.textMuted,
            onSecondary = spec.colors.textPrimary,
            tertiary = spec.colors.accentMuted,
            // Light-mode pin (F4): Tonal light pairs AccentBorderSubtle
            // with this textPrimary onTertiary; see bridge note above.
            onTertiary = spec.colors.textPrimary,
            background = spec.colors.surfaceBase,
            onBackground = spec.colors.textPrimary,
            surface = spec.colors.surfaceRaised,
            onSurface = spec.colors.textPrimary,
            surfaceVariant = spec.colors.surfaceSunken,
            onSurfaceVariant = spec.colors.textMuted,
            outline = spec.colors.borderSubtle,
            outlineVariant = spec.colors.borderStrong,
            error = spec.colors.error,
            onError = spec.colors.onError,
        )
}

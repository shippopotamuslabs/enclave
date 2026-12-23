package com.browntowndev.enclave.core.ui.theme

import androidx.compose.material3.ColorScheme

/**
 * Non-composable dispatch from a resolved [EnclaveThemeSpec] to its Material 3
 * [ColorScheme] (ENC-37). The dynamic-color override stays in the composable
 * because it needs `LocalContext`.
 *
 * F4 (Chomp round 3): `onTertiary` is pinned to `spec.colors.textPrimary`.
 * The Tonal light pairing — accentMuted AccentBorderSubtle (#7A7CFF) against
 * textPrimary (#1B1C22), about 4.98:1 — and the Tonal dark pairing are pinned
 * by `EnclaveThemeSpecTest.tonal_accentMutedVsTextPrimary_meetsWcag45InDarkAndLight`.
 */
object ColorSchemeResolver {
    fun resolve(spec: EnclaveThemeSpec): ColorScheme = TonalColorScheme.resolve(spec)
}

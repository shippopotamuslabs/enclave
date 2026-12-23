package com.browntowndev.enclave.domain.theme

/**
 * Persisted user theme selection (ENC-7). Domain stays free of Compose types;
 * the app shell maps this to the `:core:presentation:ui` mirror before the root theme.
 * Fresh installs default to System color mode. The theme family was deleted
 * (ENC-1050, ENC-1032 phase 1): only the Tonal spec remains, so no family
 * value is persisted or read at runtime. The DataStore repository performs
 * the one-time migration of any legacy stored family value.
 */
data class ThemePreferences(
    val colorMode: ColorMode = ColorMode.System,
)

enum class ColorMode {
    System,
    Light,
    Dark,
}

package com.browntowndev.enclave.domain.theme

/**
 * Persisted user theme selection (ENC-7). Domain stays free of Compose types;
 * the app shell maps this to the `:core:presentation:ui` mirror before the root theme.
 * Fresh installs default to the Shippopotamus Material (Tonal) family +
 * System (ENC-430 decision, recorded 2026-12-08). Existing installs keep
 * their persisted choice: the DataStore repository only falls back to this
 * default when no family was ever stored.
 */
data class ThemePreferences(
    val family: ThemeFamily = ThemeFamily.Tonal,
    val colorMode: ColorMode = ColorMode.System,
)

enum class ThemeFamily {
    Tonal,
    NeoBrutalist,
}

enum class ColorMode {
    System,
    Light,
    Dark,
}

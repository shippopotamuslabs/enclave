package com.browntowndev.enclave.core.ui.theme

/**
 * Composition-side theme selection (ENC-7, ENC-1050). Mirrors the domain
 * ThemePreferences; the app shell maps domain -> this type so domain
 * models never enter composables. The theme family is gone (ENC-1032):
 * only the Tonal spec remains, so color mode is the only selection.
 */
data class ThemePreferences(
    val colorMode: EnclaveColorMode = EnclaveColorMode.System,
)

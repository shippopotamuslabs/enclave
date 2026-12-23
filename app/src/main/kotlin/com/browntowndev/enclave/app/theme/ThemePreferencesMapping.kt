package com.browntowndev.enclave.app.theme

import com.browntowndev.enclave.core.ui.theme.EnclaveColorMode
import com.browntowndev.enclave.core.ui.theme.ThemePreferences as UiThemePreferences
import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemePreferences as DomainThemePreferences

/** Maps persisted domain preferences to the composition mirror (ENC-7). */
fun DomainThemePreferences.toUi(): UiThemePreferences =
    UiThemePreferences(colorMode = colorMode.toEnclaveColorMode())

fun ColorMode.toEnclaveColorMode(): EnclaveColorMode =
    when (this) {
        ColorMode.System -> EnclaveColorMode.System
        ColorMode.Light -> EnclaveColorMode.Light
        ColorMode.Dark -> EnclaveColorMode.Dark
    }

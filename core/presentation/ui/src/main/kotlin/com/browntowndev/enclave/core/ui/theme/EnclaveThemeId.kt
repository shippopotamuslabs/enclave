package com.browntowndev.enclave.core.ui.theme

/** Appearance / dark-mode policy, resolved against the system flag by the root theme. */
enum class EnclaveColorMode {
    System,
    Light,
    Dark,
}

fun EnclaveColorMode.resolveDark(isSystemDark: Boolean): Boolean =
    when (this) {
        EnclaveColorMode.System -> isSystemDark
        EnclaveColorMode.Light -> false
        EnclaveColorMode.Dark -> true
    }

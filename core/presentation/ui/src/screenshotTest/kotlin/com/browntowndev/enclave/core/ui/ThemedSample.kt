package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Shared themed-preview wrapper for screenshot tests in this package. */
@Composable
internal fun ThemedSample(
    darkTheme: Boolean,
    themeFamily: EnclaveThemeId,
    content: @Composable () -> Unit,
) {
    EnclaveTheme(darkTheme = darkTheme, themeFamily = themeFamily) {
        content()
    }
}

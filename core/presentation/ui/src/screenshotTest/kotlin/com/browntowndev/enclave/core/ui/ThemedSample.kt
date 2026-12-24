package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/** Shared themed-preview wrapper for screenshot tests in this package. */
@Composable
internal fun ThemedSample(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    EnclaveTheme(darkTheme = darkTheme) {
        content()
    }
}

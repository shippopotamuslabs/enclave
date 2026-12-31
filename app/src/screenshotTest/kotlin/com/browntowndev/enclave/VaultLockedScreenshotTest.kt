package com.browntowndev.enclave

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.presentation.VaultLockedContent

@PreviewTest
@Preview(name = "Vault Locked Tonal Light", showBackground = true)
@Composable
fun VaultLockedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        VaultLockedContent(
            errorMessage = "The device key is unavailable. Your data is not shown.",
            onRetryClick = {},
            onSignInClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "Vault Locked Tonal Dark", showBackground = true)
@Composable
fun VaultLockedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        VaultLockedContent(
            errorMessage = "The device key is unavailable. Your data is not shown.",
            onRetryClick = {},
            onSignInClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "Vault Locked No Error Tonal Light", showBackground = true)
@Composable
fun VaultLockedNoErrorTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        VaultLockedContent(errorMessage = null, onRetryClick = {}, onSignInClick = null)
    }
}

@PreviewTest
@Preview(name = "Vault Locked No Error Tonal Dark", showBackground = true)
@Composable
fun VaultLockedNoErrorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        VaultLockedContent(errorMessage = null, onRetryClick = {}, onSignInClick = {})
    }
}

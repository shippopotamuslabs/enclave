package com.browntowndev.enclave

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.presentation.EntitlementLoadingScreen
import com.browntowndev.enclave.presentation.PaywallScreen
import com.browntowndev.enclave.presentation.PaywallUiState

@PreviewTest
@Preview(name = "Paywall Tonal Light", showBackground = true)
@Composable
fun PaywallTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        PaywallScreen(uiState = PaywallUiState(), onSubscribeClick = {}, onSignOutClick = {})
    }
}

@PreviewTest
@Preview(name = "Paywall Tonal Dark", showBackground = true)
@Composable
fun PaywallTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        PaywallScreen(uiState = PaywallUiState(), onSubscribeClick = {}, onSignOutClick = {})
    }
}

@PreviewTest
@Preview(name = "Entitlement Loading Tonal Light", showBackground = true)
@Composable
fun EntitlementLoadingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EntitlementLoadingScreen(onSignOutClick = {})
    }
}

@PreviewTest
@Preview(name = "Entitlement Loading Tonal Dark", showBackground = true)
@Composable
fun EntitlementLoadingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EntitlementLoadingScreen(onSignOutClick = {})
    }
}

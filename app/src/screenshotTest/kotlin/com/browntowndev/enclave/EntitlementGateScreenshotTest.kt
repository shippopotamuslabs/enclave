package com.browntowndev.enclave

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.presentation.EntitlementErrorScreen
import com.browntowndev.enclave.presentation.EntitlementLoadingScreen
import com.browntowndev.enclave.presentation.PaywallBillingPeriod
import com.browntowndev.enclave.presentation.PaywallScreen
import com.browntowndev.enclave.presentation.PaywallUiState
import com.browntowndev.enclave.presentation.YEARLY_BILLING_UNAVAILABLE_MESSAGE

@PreviewTest
@Preview(name = "Paywall Tonal Light", showBackground = true)
@Composable
fun PaywallTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        PaywallScreen(
            uiState = PaywallUiState(),
            onSubscribeClick = {},
            onSignOutClick = {},
            onBillingPeriodSelected = {},
            onRefreshStatusClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "Paywall Tonal Dark", showBackground = true)
@Composable
fun PaywallTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        PaywallScreen(
            uiState = PaywallUiState(),
            onSubscribeClick = {},
            onSignOutClick = {},
            onBillingPeriodSelected = {},
            onRefreshStatusClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "Paywall Yearly Tonal Light", showBackground = true)
@Composable
fun PaywallYearlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        PaywallScreen(
            uiState =
                PaywallUiState(
                    billingPeriod = PaywallBillingPeriod.YEARLY,
                    yearlyBlockReason = YEARLY_BILLING_UNAVAILABLE_MESSAGE,
                ),
            onSubscribeClick = {},
            onSignOutClick = {},
            onBillingPeriodSelected = {},
            onRefreshStatusClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "Paywall Yearly Tonal Dark", showBackground = true)
@Composable
fun PaywallYearlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        PaywallScreen(
            uiState =
                PaywallUiState(
                    billingPeriod = PaywallBillingPeriod.YEARLY,
                    yearlyBlockReason = YEARLY_BILLING_UNAVAILABLE_MESSAGE,
                ),
            onSubscribeClick = {},
            onSignOutClick = {},
            onBillingPeriodSelected = {},
            onRefreshStatusClick = {},
        )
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

// ENC-1450: a fresh signed-out user sees no Sign out action.
@PreviewTest
@Preview(name = "Entitlement Loading Without Sign Out Tonal Light", showBackground = true)
@Composable
fun EntitlementLoadingWithoutSignOutTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EntitlementLoadingScreen(onSignOutClick = null)
    }
}

@PreviewTest
@Preview(name = "Entitlement Loading Without Sign Out Tonal Dark", showBackground = true)
@Composable
fun EntitlementLoadingWithoutSignOutTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EntitlementLoadingScreen(onSignOutClick = null)
    }
}

@PreviewTest
@Preview(name = "Entitlement Error Tonal Light", showBackground = true)
@Composable
fun EntitlementErrorTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EntitlementErrorScreen(onRetryClick = {}, onSignOutClick = {})
    }
}

@PreviewTest
@Preview(name = "Entitlement Error Tonal Dark", showBackground = true)
@Composable
fun EntitlementErrorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EntitlementErrorScreen(onRetryClick = {}, onSignOutClick = {})
    }
}

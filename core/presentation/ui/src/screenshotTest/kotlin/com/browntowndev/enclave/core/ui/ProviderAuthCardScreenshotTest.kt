package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCard
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardActions
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardCopy
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardUiState
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Screenshot goldens for [ProviderAuthCard] (ENC-1049, follow-up to ENC-1024):
 * Waiting, Waiting with the browser open, Connected, and Failed states across
 * Tonal Light / Dark. This is the canonical preview matrix
 * for the card; ProviderAuthCard.kt carries no production previews.
 */
@Composable
private fun ProviderAuthCardSample(state: ProviderAuthCardUiState = ProviderAuthCardUiState.Waiting("preview")) {
    ProviderAuthCard(
        state = state,
        copy =
            ProviderAuthCardCopy(
                title = "Connect GitHub",
                waitingBody = "Authorize GitHub so this action can continue.",
                waitingBrowserBody = "Finish authorization in your browser to continue.",
                failedBody = "Could not verify GitHub connection. Try again.",
                connectAction = "Connect",
                retryAction = "Retry",
                cancelAction = "Cancel",
                continueAction = "Continue",
                connectedSummary = { login, count -> "Connected as $login ($count repos)." },
            ),
        actions = ProviderAuthCardActions(),
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
    )
}

@PreviewTest
@Preview(name = "Tonal Light - Waiting", showBackground = true)
@Composable
fun ProviderAuthCardTonalLightPreview() {
    ThemedSample(darkTheme = false) {
        ProviderAuthCardSample()
    }
}

@PreviewTest
@Preview(name = "Tonal Dark - Waiting", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
fun ProviderAuthCardTonalDarkPreview() {
    ThemedSample(darkTheme = true) {
        ProviderAuthCardSample()
    }
}

@PreviewTest
@Preview(name = "Tonal Light - Browser Open", showBackground = true)
@Composable
fun ProviderAuthCardBrowserOpenTonalLightPreview() {
    ThemedSample(darkTheme = false) {
        ProviderAuthCardSample(
            state = ProviderAuthCardUiState.Waiting(requestId = "preview", isBrowserOpen = true),
        )
    }
}

@PreviewTest
@Preview(name = "Tonal Dark - Connected", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
fun ProviderAuthCardConnectedTonalDarkPreview() {
    ThemedSample(darkTheme = true) {
        ProviderAuthCardSample(
            state =
                ProviderAuthCardUiState.Connected(
                    requestId = "preview",
                    accountLogin = "octocat",
                    repositoryCount = 3,
                ),
        )
    }
}

@PreviewTest
@Preview(name = "Tonal Light - Failed", showBackground = true)
@Composable
fun ProviderAuthCardFailedTonalLightPreview() {
    ThemedSample(darkTheme = false) {
        ProviderAuthCardSample(
            state = ProviderAuthCardUiState.Failed(requestId = "preview"),
        )
    }
}


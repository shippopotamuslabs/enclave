package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Presentation state for the reusable in-chat provider sign-in card (ENC-1024). */
@Immutable
sealed interface ProviderAuthCardUiState {
    val requestId: String

    data class Waiting(
        override val requestId: String,
        val isBrowserOpen: Boolean = false,
    ) : ProviderAuthCardUiState

    data class Connected(
        override val requestId: String,
        val accountLogin: String,
        val repositoryCount: Int,
    ) : ProviderAuthCardUiState

    data class Failed(
        override val requestId: String,
        val message: String = "",
    ) : ProviderAuthCardUiState
}

/** Caller-supplied copy so any provider can reuse [ProviderAuthCard]. */
@Immutable
data class ProviderAuthCardCopy(
    val title: String,
    val waitingBody: String,
    val waitingBrowserBody: String,
    val failedBody: String,
    val connectAction: String,
    val retryAction: String,
    val cancelAction: String,
    val continueAction: String,
    val connectedSummary: (accountLogin: String, repositoryCount: Int) -> String,
)

/** Grouped callbacks for [ProviderAuthCard]. */
@Immutable
data class ProviderAuthCardActions(
    val onConnect: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onContinue: () -> Unit = {},
)

/** First-class in-chat sign-in card following EnclavePanel conventions (ENC-1024). */
@Composable
fun ProviderAuthCard(
    state: ProviderAuthCardUiState,
    copy: ProviderAuthCardCopy,
    actions: ProviderAuthCardActions,
    modifier: Modifier = Modifier,
) {
    val icon =
        when (state) {
            is ProviderAuthCardUiState.Waiting -> Icons.Default.Lock
            is ProviderAuthCardUiState.Connected -> Icons.Default.CheckCircle
            is ProviderAuthCardUiState.Failed -> Icons.Default.WarningAmber
        }
    val tint =
        when (state) {
            is ProviderAuthCardUiState.Waiting -> EnclaveThemeAccessor.colors.accent
            is ProviderAuthCardUiState.Connected -> EnclaveThemeAccessor.colors.accent
            is ProviderAuthCardUiState.Failed -> EnclaveThemeAccessor.colors.error
        }
    val body =
        when (state) {
            is ProviderAuthCardUiState.Waiting ->
                if (state.isBrowserOpen) copy.waitingBrowserBody else copy.waitingBody
            is ProviderAuthCardUiState.Connected ->
                copy.connectedSummary(state.accountLogin, state.repositoryCount)
            is ProviderAuthCardUiState.Failed -> state.message.ifBlank { copy.failedBody }
        }

    EnclavePanel(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state is ProviderAuthCardUiState.Waiting && state.isBrowserOpen) {
                    EnclaveCircularProgressIndicator(modifier = Modifier.size(18.dp))
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
                Text(
                    text = copy.title,
                    style = EnclaveThemeAccessor.spec.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
            }
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            Text(
                text = body,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (state) {
                    is ProviderAuthCardUiState.Waiting -> {
                        EnclaveTextButton(text = copy.cancelAction, onClick = actions.onCancel)
                        EnclavePrimaryButton(text = copy.connectAction, onClick = actions.onConnect)
                    }
                    is ProviderAuthCardUiState.Connected -> {
                        EnclavePrimaryButton(text = copy.continueAction, onClick = actions.onContinue)
                    }
                    is ProviderAuthCardUiState.Failed -> {
                        EnclaveTextButton(text = copy.cancelAction, onClick = actions.onCancel)
                        EnclavePrimaryButton(text = copy.retryAction, onClick = actions.onRetry)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderAuthCardPreviewSample(state: ProviderAuthCardUiState = ProviderAuthCardUiState.Waiting("preview")) {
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

@Preview(name = "Tonal Light - Waiting", showBackground = true)
@Composable
private fun ProviderAuthCardTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ProviderAuthCardPreviewSample()
    }
}

@Preview(name = "Tonal Dark - Waiting", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
private fun ProviderAuthCardTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ProviderAuthCardPreviewSample()
    }
}

@Preview(name = "Neo Light - Waiting", showBackground = true)
@Composable
private fun ProviderAuthCardNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProviderAuthCardPreviewSample()
    }
}

@Preview(name = "Neo Dark - Waiting", showBackground = true, backgroundColor = 0xFF141118)
@Composable
private fun ProviderAuthCardNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProviderAuthCardPreviewSample()
    }
}

@Preview(name = "Tonal Light - Browser Open", showBackground = true)
@Composable
private fun ProviderAuthCardBrowserOpenTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ProviderAuthCardPreviewSample(
            state = ProviderAuthCardUiState.Waiting(requestId = "preview", isBrowserOpen = true),
        )
    }
}

@Preview(name = "Tonal Dark - Connected", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
private fun ProviderAuthCardConnectedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ProviderAuthCardPreviewSample(
            state =
                ProviderAuthCardUiState.Connected(
                    requestId = "preview",
                    accountLogin = "octocat",
                    repositoryCount = 3,
                ),
        )
    }
}

@Preview(name = "Neo Light - Connected", showBackground = true)
@Composable
private fun ProviderAuthCardConnectedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProviderAuthCardPreviewSample(
            state =
                ProviderAuthCardUiState.Connected(
                    requestId = "preview",
                    accountLogin = "octocat",
                    repositoryCount = 3,
                ),
        )
    }
}

@Preview(name = "Tonal Light - Failed", showBackground = true)
@Composable
private fun ProviderAuthCardFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ProviderAuthCardPreviewSample(
            state = ProviderAuthCardUiState.Failed(requestId = "preview"),
        )
    }
}

@Preview(name = "Neo Dark - Failed", showBackground = true, backgroundColor = 0xFF141118)
@Composable
private fun ProviderAuthCardFailedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProviderAuthCardPreviewSample(
            state = ProviderAuthCardUiState.Failed(requestId = "preview"),
        )
    }
}

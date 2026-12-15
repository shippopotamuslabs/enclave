package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

@PreviewTest
@Preview(name = "ChatUnconfigured Tonal Light", showBackground = true)
@Composable
fun ChatUnconfiguredTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatUnconfiguredEmptyStateScene()
    }
}

@PreviewTest
@Preview(name = "ChatUnconfigured Tonal Dark", showBackground = true)
@Composable
fun ChatUnconfiguredTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatUnconfiguredEmptyStateScene()
    }
}

@PreviewTest
@Preview(name = "ChatUnconfigured Neo Light", showBackground = true)
@Composable
fun ChatUnconfiguredNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatUnconfiguredEmptyStateScene()
    }
}

@PreviewTest
@Preview(name = "ChatUnconfigured Neo Dark", showBackground = true)
@Composable
fun ChatUnconfiguredNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatUnconfiguredEmptyStateScene()
    }
}

@Composable
private fun ChatUnconfiguredEmptyStateScene() {
    ChatScreenSample(
        uiState =
            ChatUiState(
                messages = emptyList(),
                isChatModelConfigured = false,
            ),
        useHost = true,
    )
}

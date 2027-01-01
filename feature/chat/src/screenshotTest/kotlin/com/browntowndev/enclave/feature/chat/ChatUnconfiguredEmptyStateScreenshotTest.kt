package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@PreviewTest
@Preview(name = "ChatUnconfigured Tonal Light", showBackground = true)
@Composable
fun ChatUnconfiguredTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatUnconfiguredEmptyStateScene()
    }
}

@PreviewTest
@Preview(name = "ChatUnconfigured Tonal Dark", showBackground = true)
@Composable
fun ChatUnconfiguredTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatUnconfiguredEmptyStateScene()
    }
}

@Composable
private fun ChatUnconfiguredEmptyStateScene() {
    ChatScreenSample(
        uiState =
            ChatUiState(
                messages = emptyList(),
                chatModelConfiguration = ChatModelConfigurationUi.UNCONFIGURED,
            ),
        useHost = true,
    )
}

package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * ENC-424 shared-chat (deep link) entry goldens.
 *
 * The shared route renders through the same `ChatScreen` as Chat
 * (`SharedChatRoute` -> `HostedChatRoute` in ChatNavGraph, glass-host
 * wrapped by ENC-423) with `isReadOnly = true`: identical top-bar and
 * message-list chrome, no input dock in the bottomBar slot. Two scenes
 * pin the glass pair: hosted (the production wiring) and solid (no
 * glass host, Tonal only, where the top bar renders opaque in-flow).
 * Neo ignores the host per spec, so the hosted Neo renders double as
 * the solid evidence for that family.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of
 * detailed content; the blur itself is exercised on device (ENC-423).
 */

@PreviewTest
@Preview(name = "SharedChat Tonal Light", showBackground = true)
@Composable
fun SharedChatHostedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = true,
                    secondMessageText = "Show me the shared chat",
                ),
            useHost = true,
        )
    }
}

@PreviewTest
@Preview(name = "SharedChat Tonal Dark", showBackground = true)
@Composable
fun SharedChatHostedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = true,
                    secondMessageText = "Show me the shared chat",
                ),
            useHost = true,
        )
    }
}

@PreviewTest
@Preview(name = "SharedChat Neo Light", showBackground = true)
@Composable
fun SharedChatHostedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = true,
                    secondMessageText = "Show me the shared chat",
                ),
            useHost = true,
        )
    }
}

@PreviewTest
@Preview(name = "SharedChat Neo Dark", showBackground = true)
@Composable
fun SharedChatHostedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = true,
                    secondMessageText = "Show me the shared chat",
                ),
            useHost = true,
        )
    }
}

@PreviewTest
@Preview(name = "SharedChat Tonal Solid Light", showBackground = true)
@Composable
fun SharedChatSolidTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = true,
                    secondMessageText = "Show me the shared chat",
                ),
            useHost = false,
        )
    }
}

@PreviewTest
@Preview(name = "SharedChat Tonal Solid Dark", showBackground = true)
@Composable
fun SharedChatSolidTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = true,
                    secondMessageText = "Show me the shared chat",
                ),
            useHost = false,
        )
    }
}

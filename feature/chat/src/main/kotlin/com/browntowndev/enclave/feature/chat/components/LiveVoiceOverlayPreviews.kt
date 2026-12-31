package com.browntowndev.enclave.feature.chat.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Listening",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
internal fun LiveVoiceOverlayListeningPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.Listening(
                    userCaption = "Turn on the lights",
                    assistantCaption = "",
                    isMuted = false,
                    micLevel = 0.6f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Assistant Speaking",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
internal fun LiveVoiceOverlayAssistantSpeakingPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.AssistantSpeaking(
                    userCaption = "Tell me a joke",
                    assistantCaption = "Why did the developer go broke?",
                    isMuted = false,
                    audioLevel = 0.45f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Long Assistant Caption",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
internal fun LiveVoiceOverlayLongAssistantCaptionPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.AssistantSpeaking(
                    userCaption = "Summarize the history of computing.",
                    assistantCaption =
                        "Computing began with mechanical devices like the abacus, evolved through " +
                            "Babbage's analytical engine, and accelerated with electronic computers " +
                            "such as ENIAC. The transistor and integrated circuit made machines smaller " +
                            "and cheaper, leading to personal computers, the internet, mobile devices, " +
                            "and modern AI systems that now assist us in conversation.",
                    isMuted = false,
                    audioLevel = 0.45f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Connecting",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
internal fun LiveVoiceOverlayConnectingPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state = LiveVoiceUiState.Connecting,
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Long User Caption",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
internal fun LiveVoiceOverlayLongUserCaptionPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.Listening(
                    userCaption = "The weather today is quite warm and sunny. I was wondering if you " +
                        "could help me plan a picnic. Maybe we could find a nice spot in the park " +
                        "near the lake. What foods do you think would work best for an outdoor " +
                        "picnic on a warm day like this?",
                    assistantCaption = "",
                    isMuted = false,
                    micLevel = 0.3f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Long User And Assistant",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
internal fun LiveVoiceOverlayLongUserAndAssistantPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.AssistantSpeaking(
                    userCaption = "Summarize the entire history of computing from mechanical devices " +
                        "to modern AI systems and explain how each era influenced the next.",
                    assistantCaption = "Computing began with mechanical devices like the abacus, " +
                        "evolved through Babbage's analytical engine, and accelerated with electronic " +
                        "computers such as ENIAC. The transistor and integrated circuit made machines " +
                        "smaller and cheaper, leading to personal computers, the internet, mobile " +
                        "devices, and modern AI systems that now assist us in conversation.",
                    isMuted = false,
                    audioLevel = 0.45f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Empty Captions",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
internal fun LiveVoiceOverlayEmptyCaptionsPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.Listening(
                    userCaption = "",
                    assistantCaption = "",
                    isMuted = false,
                    micLevel = 0f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

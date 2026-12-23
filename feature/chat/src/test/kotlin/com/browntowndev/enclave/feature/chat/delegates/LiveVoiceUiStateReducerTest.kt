package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.ToolCallBannerKind
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * ENC-903: pins every `LiveVoiceUiState` transition in
 * [LiveVoiceUiStateReducer], including the no-op guards the coordinator
 * relied on when the transitions were scattered `_state.value` writes.
 */
class LiveVoiceUiStateReducerTest {
    private val banner = ToolCallBannerUi(kind = ToolCallBannerKind.SEARCH, label = "Searching")

    private val snapshot = LiveVoiceUiSnapshot(
        userCaption = "user words",
        assistantCaption = "assistant words",
        isMuted = true,
        micLevel = 0.4f,
        audioLevel = 0.6f,
        activeToolCallBanner = banner,
    )

    private val listening = LiveVoiceUiState.Listening(
        userCaption = "old user",
        assistantCaption = "old assistant",
        isMuted = false,
        micLevel = 0.1f,
    )

    private val speaking = LiveVoiceUiState.AssistantSpeaking(
        userCaption = "old user",
        assistantCaption = "old assistant",
        isMuted = false,
        audioLevel = 0.2f,
    )

    @Test
    @DisplayName("reducer: session start request moves any state to Connecting")
    fun sessionStartRequestedGoesToConnecting() {
        assertEquals(
            LiveVoiceUiState.Connecting,
            LiveVoiceUiStateReducer.reduce(LiveVoiceUiState.Idle, LiveVoiceUiEvent.SessionStartRequested),
        )
        assertEquals(
            LiveVoiceUiState.Connecting,
            LiveVoiceUiStateReducer.reduce(speaking, LiveVoiceUiEvent.SessionStartRequested),
        )
    }

    @Test
    @DisplayName("reducer: failure moves any state to Error with the event message")
    fun failedGoesToError() {
        assertEquals(
            LiveVoiceUiState.Error("boom"),
            LiveVoiceUiStateReducer.reduce(LiveVoiceUiState.Connecting, LiveVoiceUiEvent.Failed("boom")),
        )
        assertEquals(
            LiveVoiceUiState.Error("mic gone"),
            LiveVoiceUiStateReducer.reduce(listening, LiveVoiceUiEvent.Failed("mic gone")),
        )
    }

    @Test
    @DisplayName("reducer: connected enters Listening at mic level 0 with no banner")
    fun connectedEntersListeningAtZeroLevel() {
        assertEquals(
            LiveVoiceUiState.Listening(
                userCaption = "user words",
                assistantCaption = "assistant words",
                isMuted = true,
                micLevel = 0f,
                activeToolCallBanner = null,
            ),
            LiveVoiceUiStateReducer.reduce(LiveVoiceUiState.Connecting, LiveVoiceUiEvent.Connected(snapshot)),
        )
    }

    @Test
    @DisplayName("reducer: assistant audio enters AssistantSpeaking from the snapshot")
    fun assistantAudioEntersSpeaking() {
        assertEquals(
            LiveVoiceUiState.AssistantSpeaking(
                userCaption = "user words",
                assistantCaption = "assistant words",
                isMuted = true,
                audioLevel = 0.6f,
                activeToolCallBanner = banner,
            ),
            LiveVoiceUiStateReducer.reduce(listening, LiveVoiceUiEvent.AssistantAudio(snapshot)),
        )
    }

    @Test
    @DisplayName("reducer: listening activation (barge-in) enters Listening at the mic level, banner dropped")
    fun listeningActivatedEntersListeningWithMicLevel() {
        assertEquals(
            LiveVoiceUiState.Listening(
                userCaption = "user words",
                assistantCaption = "assistant words",
                isMuted = true,
                micLevel = 0.4f,
                activeToolCallBanner = null,
            ),
            LiveVoiceUiStateReducer.reduce(speaking, LiveVoiceUiEvent.ListeningActivated(snapshot)),
        )
    }

    @Test
    @DisplayName("reducer: listening-after-assistant transitions only from Speaking or Listening")
    fun listeningAfterAssistantGuard() {
        val expected = LiveVoiceUiState.Listening(
            userCaption = "user words",
            assistantCaption = "assistant words",
            isMuted = true,
            micLevel = 0.4f,
            activeToolCallBanner = null,
        )

        assertEquals(expected, LiveVoiceUiStateReducer.reduce(speaking, LiveVoiceUiEvent.ListeningAfterAssistant(snapshot)))
        assertEquals(expected, LiveVoiceUiStateReducer.reduce(listening, LiveVoiceUiEvent.ListeningAfterAssistant(snapshot)))
        assertSame(
            LiveVoiceUiState.Idle,
            LiveVoiceUiStateReducer.reduce(LiveVoiceUiState.Idle, LiveVoiceUiEvent.ListeningAfterAssistant(snapshot)),
        )
        assertSame(
            LiveVoiceUiState.Connecting,
            LiveVoiceUiStateReducer.reduce(
                LiveVoiceUiState.Connecting,
                LiveVoiceUiEvent.ListeningAfterAssistant(snapshot),
            ),
        )
        val error = LiveVoiceUiState.Error("boom")
        assertSame(error, LiveVoiceUiStateReducer.reduce(error, LiveVoiceUiEvent.ListeningAfterAssistant(snapshot)))
    }

    @Test
    @DisplayName("reducer: refresh rewrites Listening from the snapshot including banner")
    fun refreshRewritesListening() {
        assertEquals(
            LiveVoiceUiState.Listening(
                userCaption = "user words",
                assistantCaption = "assistant words",
                isMuted = true,
                micLevel = 0.4f,
                activeToolCallBanner = banner,
            ),
            LiveVoiceUiStateReducer.reduce(listening, LiveVoiceUiEvent.Refresh(snapshot)),
        )
    }

    @Test
    @DisplayName("reducer: refresh rewrites AssistantSpeaking from the snapshot including banner")
    fun refreshRewritesSpeaking() {
        assertEquals(
            LiveVoiceUiState.AssistantSpeaking(
                userCaption = "user words",
                assistantCaption = "assistant words",
                isMuted = true,
                audioLevel = 0.6f,
                activeToolCallBanner = banner,
            ),
            LiveVoiceUiStateReducer.reduce(speaking, LiveVoiceUiEvent.Refresh(snapshot)),
        )
    }

    @Test
    @DisplayName("reducer: refresh leaves Idle, Connecting, and Error untouched")
    fun refreshLeavesOtherStatesUntouched() {
        assertSame(
            LiveVoiceUiState.Idle,
            LiveVoiceUiStateReducer.reduce(LiveVoiceUiState.Idle, LiveVoiceUiEvent.Refresh(snapshot)),
        )
        assertSame(
            LiveVoiceUiState.Connecting,
            LiveVoiceUiStateReducer.reduce(LiveVoiceUiState.Connecting, LiveVoiceUiEvent.Refresh(snapshot)),
        )
        val error = LiveVoiceUiState.Error("boom")
        assertSame(error, LiveVoiceUiStateReducer.reduce(error, LiveVoiceUiEvent.Refresh(snapshot)))
    }

    @Test
    @DisplayName("reducer: teardown resets to Idle only when resetToIdle is set")
    fun teardownHonorsResetFlag() {
        assertEquals(
            LiveVoiceUiState.Idle,
            LiveVoiceUiStateReducer.reduce(speaking, LiveVoiceUiEvent.Teardown(resetToIdle = true)),
        )
        assertSame(
            speaking,
            LiveVoiceUiStateReducer.reduce(speaking, LiveVoiceUiEvent.Teardown(resetToIdle = false)),
        )
    }
}

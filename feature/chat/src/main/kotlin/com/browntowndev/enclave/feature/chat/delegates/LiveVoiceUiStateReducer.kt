package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi

/**
 * Point-in-time copy of the coordinator fields the UI state mirrors.
 * The coordinator owns these fields (persistence reads them directly);
 * the reducer only shapes them into [LiveVoiceUiState].
 */
internal data class LiveVoiceUiSnapshot(
    val userCaption: String,
    val assistantCaption: String,
    val isMuted: Boolean,
    val micLevel: Float,
    val audioLevel: Float,
    val activeToolCallBanner: ToolCallBannerUi?,
)

/** Every input that may change [LiveVoiceUiState]. */
internal sealed interface LiveVoiceUiEvent {
    data object SessionStartRequested : LiveVoiceUiEvent

    data class Failed(
        val message: String,
    ) : LiveVoiceUiEvent

    data class Connected(
        val snapshot: LiveVoiceUiSnapshot,
    ) : LiveVoiceUiEvent

    data class AssistantAudio(
        val snapshot: LiveVoiceUiSnapshot,
    ) : LiveVoiceUiEvent

    data class ListeningActivated(
        val snapshot: LiveVoiceUiSnapshot,
    ) : LiveVoiceUiEvent

    data class ListeningAfterAssistant(
        val snapshot: LiveVoiceUiSnapshot,
    ) : LiveVoiceUiEvent

    data class Refresh(
        val snapshot: LiveVoiceUiSnapshot,
    ) : LiveVoiceUiEvent

    data class Teardown(
        val resetToIdle: Boolean,
    ) : LiveVoiceUiEvent
}

/**
 * Pure transition table for [LiveVoiceUiState] (ENC-903): events in, new
 * state out. All `LiveVoiceUiState` constructions for session transitions
 * live here; `LiveVoiceCoordinator` keeps the fields and side effects and
 * only dispatches events.
 */
internal object LiveVoiceUiStateReducer {
    fun reduce(
        state: LiveVoiceUiState,
        event: LiveVoiceUiEvent,
    ): LiveVoiceUiState =
        when (event) {
            LiveVoiceUiEvent.SessionStartRequested -> LiveVoiceUiState.Connecting
            is LiveVoiceUiEvent.Failed -> LiveVoiceUiState.Error(event.message)
            is LiveVoiceUiEvent.Connected ->
                LiveVoiceUiState.Listening(
                    userCaption = event.snapshot.userCaption,
                    assistantCaption = event.snapshot.assistantCaption,
                    isMuted = event.snapshot.isMuted,
                    micLevel = 0f,
                )
            is LiveVoiceUiEvent.AssistantAudio ->
                LiveVoiceUiState.AssistantSpeaking(
                    userCaption = event.snapshot.userCaption,
                    assistantCaption = event.snapshot.assistantCaption,
                    isMuted = event.snapshot.isMuted,
                    audioLevel = event.snapshot.audioLevel,
                    activeToolCallBanner = event.snapshot.activeToolCallBanner,
                )
            is LiveVoiceUiEvent.ListeningActivated ->
                LiveVoiceUiState.Listening(
                    userCaption = event.snapshot.userCaption,
                    assistantCaption = event.snapshot.assistantCaption,
                    isMuted = event.snapshot.isMuted,
                    micLevel = event.snapshot.micLevel,
                )
            is LiveVoiceUiEvent.ListeningAfterAssistant ->
                if (state is LiveVoiceUiState.AssistantSpeaking || state is LiveVoiceUiState.Listening) {
                    LiveVoiceUiState.Listening(
                        userCaption = event.snapshot.userCaption,
                        assistantCaption = event.snapshot.assistantCaption,
                        isMuted = event.snapshot.isMuted,
                        micLevel = event.snapshot.micLevel,
                    )
                } else {
                    state
                }
            is LiveVoiceUiEvent.Refresh ->
                when (state) {
                    is LiveVoiceUiState.Listening ->
                        state.copy(
                            userCaption = event.snapshot.userCaption,
                            assistantCaption = event.snapshot.assistantCaption,
                            isMuted = event.snapshot.isMuted,
                            micLevel = event.snapshot.micLevel,
                            activeToolCallBanner = event.snapshot.activeToolCallBanner,
                        )
                    is LiveVoiceUiState.AssistantSpeaking ->
                        state.copy(
                            userCaption = event.snapshot.userCaption,
                            assistantCaption = event.snapshot.assistantCaption,
                            isMuted = event.snapshot.isMuted,
                            audioLevel = event.snapshot.audioLevel,
                            activeToolCallBanner = event.snapshot.activeToolCallBanner,
                        )
                    else -> state
                }
            is LiveVoiceUiEvent.Teardown ->
                if (event.resetToIdle) {
                    LiveVoiceUiState.Idle
                } else {
                    state
                }
        }
}

package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.feature.chat.ChatInputDeps
import com.browntowndev.enclave.feature.chat.ChatUiDeps
import com.browntowndev.enclave.feature.chat.ChatUiState
import kotlinx.coroutines.CoroutineScope

/**
 * Voice actions for [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395):
 * text-to-speech playback, microphone dictation entry, and live voice.
 * Playback and session state live in [TtsController], [SpeechInputCoordinator],
 * and [LiveVoiceCoordinator]; this class holds the mutual-exclusion glue.
 */
class ChatVoiceActions(
    private val inputDeps: ChatInputDeps,
    private val uiDeps: ChatUiDeps,
    private val scope: CoroutineScope,
    private val uiState: () -> ChatUiState,
) {
    private val ttsController: TtsController
        get() = inputDeps.ttsController

    private val speechInputCoordinator: SpeechInputCoordinator
        get() = inputDeps.speechInputCoordinator

    private val chatInputCoordinator: ChatInputCoordinator
        get() = inputDeps.chatInputCoordinator

    private val liveVoiceCoordinator: LiveVoiceCoordinator
        get() = uiDeps.liveVoiceCoordinator

    fun onPlayTts(text: String) {
        ttsController.onPlayTts(
            text = text,
            scope = scope,
            hasTtsProviderAssigned = uiState().hasTtsProviderAssigned,
        )
    }

    fun onStopTts() = ttsController.onStopTts()

    fun onPauseTts() = ttsController.onPauseTts()

    fun onMicClick() {
        speechInputCoordinator.onMicClick(scope, chatInputCoordinator.inputText.value) { text ->
            chatInputCoordinator.onInputChange(text)
        }
    }

    fun onStartLiveVoice() {
        onStopTts()
        speechInputCoordinator.stopListening()
        liveVoiceCoordinator.start(
            scope = scope,
            chatId = uiState().chatId?.let { ChatId(it) },
        )
    }

    fun onEndLiveVoice() {
        liveVoiceCoordinator.end(scope)
    }

    fun onToggleMute() {
        liveVoiceCoordinator.toggleMute()
    }
}

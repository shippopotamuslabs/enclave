package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ChatId

/**
 * Voice, TTS, and optional-pack events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.onPlayTts(text: String) {
    ttsController.onPlayTts(
        text = text,
        scope = vmScope,
        hasTtsProviderAssigned = uiState.value.hasTtsProviderAssigned,
    )
}

fun ChatViewModel.onStopTts() = ttsController.onStopTts()

fun ChatViewModel.onPauseTts() = ttsController.onPauseTts()

fun ChatViewModel.onMicClick() {
    speechInputCoordinator.onMicClick(vmScope, chatInputCoordinator.inputText.value) { text ->
        chatInputCoordinator.onInputChange(text)
    }
}

fun ChatViewModel.onStartLiveVoice() {
    onStopTts()
    speechInputCoordinator.stopListening()
    liveVoiceCoordinator.start(
        scope = vmScope,
        chatId = uiState.value.chatId?.let { ChatId(it) },
    )
}

fun ChatViewModel.onEndLiveVoice() {
    liveVoiceCoordinator.end(vmScope)
}

fun ChatViewModel.onToggleMute() {
    liveVoiceCoordinator.toggleMute()
}

fun ChatViewModel.onDownloadOptionalPack() = optionalPackCoordinator.onDownload(vmScope)

fun ChatViewModel.onDeclineOptionalPack() = optionalPackCoordinator.onDecline(vmScope)

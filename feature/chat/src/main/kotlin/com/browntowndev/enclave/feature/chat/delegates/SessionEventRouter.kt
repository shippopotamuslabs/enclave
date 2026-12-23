package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState

internal suspend fun LiveVoiceCoordinator.handleLiveVoiceEvent(event: LiveVoiceEvent) {
    if (isTearingDown) return
    loggingPort.debug(LiveVoiceCoordinator.TAG, "Live Voice event: ${event::class.simpleName}")
    when (event) {
        LiveVoiceEvent.Connected -> handleConnected()
        is LiveVoiceEvent.UserTranscriptDelta -> handleUserTranscriptDelta(event)
        is LiveVoiceEvent.UserTranscriptDone -> handleUserTranscriptDone(event)
        is LiveVoiceEvent.AssistantTranscriptDelta -> handleAssistantTranscriptDelta(event)
        is LiveVoiceEvent.AssistantTranscriptDone -> handleAssistantTranscriptDone(event)
        is LiveVoiceEvent.AssistantAudioChunk -> handleAssistantAudioChunk(event)
        LiveVoiceEvent.SpeechStarted -> handleSpeechStarted()
        is LiveVoiceEvent.Error -> handleError(event)
        LiveVoiceEvent.Closed -> handleClosed()
        LiveVoiceEvent.AssistantResponseComplete -> handleAssistantResponseComplete()
        LiveVoiceEvent.SpeechStopped -> handleSpeechStopped()
        is LiveVoiceEvent.ToolCallRequested ->
            toolCallExecutor.handleRequested(event)
    }
}

internal fun LiveVoiceCoordinator.handleConnected() {
    voiceChatAudioRouteUseCase.activateSpeakerphone()
    _state.value =
        LiveVoiceUiState.Listening(
            userCaption = userCaption,
            assistantCaption = assistantCaption,
            isMuted = isMuted,
            micLevel = 0f,
        )
    startCapturePump()
}

internal fun LiveVoiceCoordinator.handleUserTranscriptDelta(event: LiveVoiceEvent.UserTranscriptDelta) {
    userCaption += event.text
    updateActiveUiState()
}

internal fun LiveVoiceCoordinator.handleUserTranscriptDone(event: LiveVoiceEvent.UserTranscriptDone) {
    if (turnPersisted) {
        turnPersisted = false
        assistantTranscriptFinalized = false
        responseCompleteAwaitingTranscript = false
        currentAssistantMessageId = null
        turnWebSearchSources.clear()
    }
    userCaption = event.text
    if (event.text.isNotBlank()) {
        registerAllowedExtractUrlsUseCase(chatId, event.text)
    }
    updateActiveUiState()
}

internal fun LiveVoiceCoordinator.handleAssistantTranscriptDelta(event: LiveVoiceEvent.AssistantTranscriptDelta) {
    if (shouldIgnoreAssistantTranscriptEvents() || turnPersisted) return
    // Begin only on the first delta of a turn: re-beginning on every
    // delta wipes the accumulated caption (ENC-637 delta-only flow).
    if (_state.value is LiveVoiceUiState.Listening && !isAssistantResponseActive) {
        beginAssistantTurn()
    }
    assistantCaption += event.text
    updateActiveUiState()
}

internal suspend fun LiveVoiceCoordinator.handleAssistantTranscriptDone(event: LiveVoiceEvent.AssistantTranscriptDone) {
    if (shouldIgnoreAssistantTranscriptEvents() || turnPersisted) return
    assistantCaption = event.text
    assistantTranscriptFinalized = true
    if (responseCompleteAwaitingTranscript) {
        persistCurrentTurnOnce()
        responseCompleteAwaitingTranscript = false
        turnPersisted = false
        assistantTranscriptFinalized = false
    }
    updateActiveUiState()
}

internal suspend fun LiveVoiceCoordinator.handleAssistantAudioChunk(event: LiveVoiceEvent.AssistantAudioChunk) {
    if (shouldIgnoreAssistantAudioChunk()) return
    if (_state.value !is LiveVoiceUiState.AssistantSpeaking) {
        beginAssistantTurn()
    }
    ensurePlayerInitialized()
    if (!playbackStarted) {
        streamingAudioPlaybackUseCase.startPlayback()
        playbackStarted = true
    }
    streamingAudioPlaybackUseCase.enqueueChunk(event.pcm16)
    enqueueAssistantAudioLevelSamples(event.pcm16)
    advanceAssistantAudioLevel()
    _state.value =
        LiveVoiceUiState.AssistantSpeaking(
            userCaption = userCaption,
            assistantCaption = assistantCaption,
            isMuted = isMuted,
            audioLevel = latestAssistantAudioLevel,
            activeToolCallBanner = activeToolCallBanner,
        )
}

internal suspend fun LiveVoiceCoordinator.handleSpeechStarted() {
    if (!isInterruptibleAssistantOutput()) return
    loggingPort.debug(LiveVoiceCoordinator.TAG, "Server detected user speech during assistant playback")
    interruptAssistantOutput(persistPartialTurn = false)
}

internal fun LiveVoiceCoordinator.handleError(event: LiveVoiceEvent.Error) {
    if (isBenignLiveVoiceError(event.message)) {
        loggingPort.debug(LiveVoiceCoordinator.TAG, "Ignoring benign live voice error: ${event.message}")
        return
    }
    _state.value = LiveVoiceUiState.Error(event.message)
    teardown(resetToIdle = false)
}

internal fun LiveVoiceCoordinator.handleClosed() {
    teardown(resetToIdle = true)
}

package com.browntowndev.enclave.feature.chat.delegates

internal suspend fun LiveVoiceCoordinator.handleAssistantResponseComplete() {
    isAssistantResponseActive = false
    val wasAlreadyPersisted = turnPersisted
    finalizeAssistantTurnPersistence()
    transitionToListeningAfterAssistant()
    if (turnPersisted) {
        turnPersisted = false
        assistantTranscriptFinalized = false
    }
    if (!wasAlreadyPersisted) {
        assistantResponseCancelled = false
    }
}

internal fun LiveVoiceCoordinator.handleSpeechStopped() {
    userBargeInActive = false
    suppressAssistantOutput = false
    assistantResponseCancelled = false
    bargeInDetector.resetBargeInState()
    transitionToListeningAfterAssistant()
}

internal fun LiveVoiceCoordinator.shouldIgnoreAssistantTranscriptEvents(): Boolean =
    assistantResponseCancelled || userBargeInActive || suppressAssistantOutput

internal fun LiveVoiceCoordinator.shouldIgnoreAssistantAudioChunk(): Boolean =
    isTearingDown || assistantResponseCancelled || suppressAssistantOutput || turnPersisted

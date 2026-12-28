package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.feature.chat.chatCoroutineExceptionHandler
import com.browntowndev.enclave.feature.chat.handleChatFailure
import com.browntowndev.enclave.application.usecase.chat.LiveVoiceSessionOpenResult
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.domain.util.RealtimeAudioCaptureGain
import com.browntowndev.enclave.domain.util.formatFixed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

internal fun LiveVoiceCoordinator.resetSessionState(
    scope: CoroutineScope,
    chatId: ChatId?,
) {
    activeScope = scope
    this.chatId = chatId
    userCaption = ""
    assistantCaption = ""
    isMuted = false
    playerInitialized = false
    playbackStarted = false
    captureAudioSessionId = null
    isEchoCancellationActive = false
    userBargeInActive = false
    suppressAssistantOutput = false
    bargeInDetector.resetBargeInState()
    isAssistantResponseActive = false
    turnPersisted = false
    assistantTranscriptFinalized = false
    responseCompleteAwaitingTranscript = false
    assistantResponseCancelled = false
    acceptedToolCallIds.clear()
    currentAssistantMessageId = null
    turnWebSearchSources.clear()
    taintTracker.reset()
    latestMicLevel = 0f
    resetAssistantAudioVisualization()
    dispatchLiveVoiceUiEvent(LiveVoiceUiEvent.SessionStartRequested)
}

internal fun LiveVoiceCoordinator.startSessionOpen(
    scope: CoroutineScope,
    generation: Int,
) {
    startJob =
        scope.launch(
            errorHandler.chatCoroutineExceptionHandler(
                "chat.livevoice.start",
                "Failed to start Live Voice",
                "",
                classification = FailureClassification.EXCEPTIONAL,
            ),
        ) {
            liveVoiceSessionController.open().fold(
                onSuccess = { openResult -> onSessionOpened(scope, generation, openResult) },
                onFailure = { error -> onSessionOpenFailed(generation, error) },
            )
        }
}

internal suspend fun LiveVoiceCoordinator.onSessionOpened(
    scope: CoroutineScope,
    generation: Int,
    openResult: LiveVoiceSessionOpenResult,
) {
    if (generation != sessionGeneration) {
        // Stale open: never attach, so this session can
        // never be routed to; close it here instead.
        try {
            openResult.session.close()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort cleanup of a stale session; log and continue.
            loggingPort.warning(LiveVoiceCoordinator.TAG, "Failed to close stale Live Voice session", e)
        }
        return
    }
    liveVoiceSessionController.attach(openResult.session)
    currentAsset = openResult.asset
    applyProviderConfig(openResult.asset)
    subscribeToEvents(scope, generation)
}

internal fun LiveVoiceCoordinator.onSessionOpenFailed(
    generation: Int,
    error: Throwable,
) {
    if (generation != sessionGeneration) return
    errorHandler.handleChatFailure(
        operationName = "chat.livevoice.start",
        userMessage = error.message ?: "Failed to start Live Voice",
        cause = error,
        devMessage = "Failed to start Live Voice",
    )
    dispatchLiveVoiceUiEvent(
        LiveVoiceUiEvent.Failed(error.message ?: "Failed to start Live Voice"),
    )
}

internal suspend fun LiveVoiceCoordinator.maybeInterruptForBargeIn(micLevel: Float) {
    if (!isInterruptibleAssistantOutput() || isMuted) return
    bargeInDetector.updateBaseline(micLevel)
    if (userBargeInActive || !bargeInDetector.observeHighEnergy(micLevel, shouldUseFullDuplexCapture())) {
        return
    }
    loggingPort.debug(
        LiveVoiceCoordinator.TAG,
        "Local barge-in detected at mic level ${micLevel.formatFixed(3)}",
    )
    interruptAssistantOutput(persistPartialTurn = true)
}

internal fun LiveVoiceCoordinator.uploadFrameFor(
    frame: ByteArray,
    mayUploadMic: Boolean,
): ByteArray? =
    when (_state.value) {
        is LiveVoiceUiState.Listening -> listeningUploadFrame(frame, mayUploadMic)
        is LiveVoiceUiState.AssistantSpeaking ->
            if (mayUploadMic) {
                RealtimeAudioCaptureGain.amplifyPcm16Le(frame, LiveVoiceCoordinator.ASSISTANT_MIC_UPLOAD_GAIN)
            } else {
                null
            }
        else -> null
    }

internal fun LiveVoiceCoordinator.listeningUploadFrame(
    frame: ByteArray,
    mayUploadMic: Boolean,
): ByteArray? {
    // Tail playback can still be draining while UI is Listening; keep counting
    // consecutive loud frames so local barge-in can stop buffered audio.
    if (!playbackStarted) {
        bargeInDetector.resetHighEnergyCount()
    }
    return if (mayUploadMic) {
        RealtimeAudioCaptureGain.amplifyPcm16Le(frame, LiveVoiceCoordinator.LISTENING_MIC_UPLOAD_GAIN)
    } else {
        null
    }
}

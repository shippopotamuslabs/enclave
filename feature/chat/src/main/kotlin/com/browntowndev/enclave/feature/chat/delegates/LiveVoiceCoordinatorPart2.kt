package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.feature.chat.chatCoroutineExceptionHandler
import com.browntowndev.enclave.feature.chat.chatFailureErrorType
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
                LiveVoiceCoordinator.START_OPERATION_NAME,
                LiveVoiceCoordinator.START_FAILURE_MESSAGE,
                "",
                classification = FailureClassification.EXCEPTIONAL,
            ),
        ) {
            val openResult = liveVoiceSessionController.open()
            if (openResult.isSuccess) {
                onSessionOpened(scope, generation, openResult.getOrThrow())
            } else {
                onSessionOpenFailed(
                    generation,
                    openResult.exceptionOrNull() ?: IllegalStateException(LiveVoiceCoordinator.START_FAILURE_MESSAGE),
                )
            }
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
            DebugLog.w(LiveVoiceCoordinator.TAG, "Failed to close stale Live Voice session", e)
        }
        return
    }
    liveVoiceSessionController.attach(openResult.session)
    currentAsset = openResult.asset
    applyProviderConfig(openResult.asset)
    subscribeToEvents(scope, generation)
}

internal suspend fun LiveVoiceCoordinator.onSessionOpenFailed(
    generation: Int,
    error: Throwable,
) {
    if (generation != sessionGeneration) return
    // The emit suspends; the helper records the outcome first, then
    // gates the Failed dispatch on the generation still being current.
    emitLiveVoiceFailureOutcomeIfCurrentGeneration(
        generation,
        LiveVoiceCoordinator.START_OPERATION_NAME,
        LiveVoiceCoordinator.START_FAILURE_MESSAGE,
        error,
    ) {
        dispatchLiveVoiceUiEvent(
            LiveVoiceUiEvent.Failed(error.message ?: LiveVoiceCoordinator.START_FAILURE_MESSAGE),
        )
    }
}

/**
 * Record-only failure outcome for Live Voice open/capture failures
 * (ENC-1189): the local Failed state already renders the failure
 * inline, so recording must not also emit to the global snackbar
 * queue through the view-model error handler (a blank user message
 * still shows generic copy there). Mirrors the handler's expected-
 * failure recording: one local warning plus one EXPECTED outcome.
 */
internal suspend fun LiveVoiceCoordinator.emitLiveVoiceFailureOutcome(
    operationName: String,
    devMessage: String,
    error: Throwable,
) {
    DebugLog.w(operationName, devMessage, error)
    operationOutcomeEmitter.emitFailure(
        tag = LiveVoiceCoordinator.TAG,
        warningPrefix = "Failed to emit live voice operation outcome",
        operationName = operationName,
        errorType = chatFailureErrorType(error),
    )
}

/**
 * Emit a failure outcome, then run [action] only when [generation] is
 * still current. The emit suspends, so a new session may have started
 * meanwhile; the stale attempt's outcome is already recorded by the
 * emit, so only the action is gated on the generation.
 */
internal suspend fun LiveVoiceCoordinator.emitLiveVoiceFailureOutcomeIfCurrentGeneration(
    generation: Int,
    operationName: String,
    devMessage: String,
    error: Throwable,
    action: suspend () -> Unit,
) {
    emitLiveVoiceFailureOutcome(operationName, devMessage, error)
    if (generation == sessionGeneration) action()
}

internal suspend fun LiveVoiceCoordinator.maybeInterruptForBargeIn(micLevel: Float) {
    if (!isInterruptibleAssistantOutput() || isMuted) return
    bargeInDetector.updateBaseline(micLevel)
    if (userBargeInActive || !bargeInDetector.observeHighEnergy(micLevel, shouldUseFullDuplexCapture())) {
        return
    }
    DebugLog.d(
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

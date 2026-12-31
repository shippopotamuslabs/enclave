package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.util.RealtimeAudioCaptureGain
import com.browntowndev.enclave.domain.util.formatFixed
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState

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

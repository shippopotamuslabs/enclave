package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.application.port.inference.WhisperInferencePort
import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import java.io.IOException

internal class ListenToSpeechPipeline(
    private val audioCapturePort: AudioCapturePort,
    private val whisperInferencePort: WhisperInferencePort,
    private val utilityModelFilePort: UtilityModelFilePort,
    private val clock: Clock,
    private val streamingSttPort: StreamingSttPort,
) {
    /**
     * Opens the relay audio channel + collection job in cloud
     * mode; both null in local mode (no session, no partials).
     */
    internal fun ProducerScope<SpeechState>.startRelaySession(
        isCloud: Boolean,
        session: DictationSession,
    ): Pair<Channel<FloatArray>?, Job?> {
        val channel = if (isCloud) Channel<FloatArray>(Channel.UNLIMITED) else null
        return channel to channel?.let { launchRelayCollection(it, session) }
    }

    internal suspend fun ProducerScope<SpeechState>.initializeLocalModeOrReportError(
        session: DictationSession,
    ): Boolean {
        if (!initializeWhisperOrFalse()) {
            send(SpeechState.Error("Whisper model is not downloaded."))
            return false
        }
        session.whisperInitialized = true
        return true
    }

    internal suspend fun initializeWhisperOrFalse(): Boolean {
        val modelPath = utilityModelFilePort.resolveUtilityModelPath(UtilityType.WHISPER) ?: return false
        whisperInferencePort.initialize(modelPath)
        return true
    }

    internal suspend fun ProducerScope<SpeechState>.captureUtterance(
        stopSignal: StateFlow<Boolean>,
        session: DictationSession,
        relayAudio: Channel<FloatArray>?,
    ) {
        var speechActive = false
        var lastSpeechMs = 0L
        val startTimeMs = clock.currentTimeMillis()
        var loopActive = true

        audioCapturePort
            .audioChunks()
            .takeWhile { loopActive && !stopSignal.value }
            .collect { chunk ->
                val now = clock.currentTimeMillis()
                val energy = chunk.calculateEnergy()

                // Once a relay partial lands it owns the display:
                // further bare Listening states would overwrite it
                // on the single-state flow and flicker the text away.
                if (!session.relay.hasPartial) {
                    send(SpeechState.Listening(energy.rms, now))
                }

                if (energy.hasSpeech) {
                    speechActive = true
                    lastSpeechMs = now
                }

                if (speechActive) {
                    session.recordChunk(chunk, relayAudio)
                }

                if (shouldFinalize(speechActive, lastSpeechMs, startTimeMs, now)) {
                    loopActive = false
                }
            }
    }

    internal fun ProducerScope<SpeechState>.launchRelayCollection(
        channel: Channel<FloatArray>,
        session: DictationSession,
    ): Job =
        launch {
            val result =
                suspendRunCatching {
                    streamingSttPort.stream(channel.receiveAsFlow()).collect { event ->
                        when (event) {
                            StreamingSttEvent.Ready -> Unit
                            is StreamingSttEvent.Partial -> {
                                session.relay.onPartial()
                                send(SpeechState.Partial(event.text))
                            }

                            is StreamingSttEvent.Final -> session.relay.finalText = event.text
                            is StreamingSttEvent.Failed -> session.relay.failureReason = event.failure
                        }
                    }
                }
            result.exceptionOrNull()?.let { failure ->
                session.relay.failureReason =
                    if (failure is IOException) {
                        StreamingSttFailure.NETWORK_ERROR
                    } else {
                        StreamingSttFailure.UNAVAILABLE
                    }
            }
        }

    internal suspend fun ProducerScope<SpeechState>.finishCapturedUtterance(
        session: DictationSession,
        isCloud: Boolean,
        dictationStyle: DictationStyle,
        isPromptMode: Boolean,
        initialText: String,
    ) {
        if (session.buffer.isEmpty()) return
        send(SpeechState.Transcribing)
        finishUtterance(
            session = session,
            isCloud = isCloud,
            dictationStyle = dictationStyle,
            isPromptMode = isPromptMode,
            initialText = initialText,
        )
    }

    /**
     * Resolves the buffered utterance to a [SpeechState.FinalText]
     * (relay final or visible local fallback) or an
     * [SpeechState.Error] when neither path can transcribe.
     */
    internal suspend fun ProducerScope<SpeechState>.finishUtterance(
        session: DictationSession,
        isCloud: Boolean,
        dictationStyle: DictationStyle,
        isPromptMode: Boolean,
        initialText: String,
    ) {
        var rawTranscript = session.relay.finalText?.trim()?.takeIf { it.isNotEmpty() }
        val usedLocalFallback = isCloud && rawTranscript == null
        val cloudFailure =
            session.relay.failureReason
                ?: if (isCloud && rawTranscript == null) StreamingSttFailure.EMPTY_TRANSCRIPT else null
        if (rawTranscript == null) {
            val resolution = resolveFallbackTranscript(session)
            if (resolution.modelMissing) {
                send(
                    SpeechState.Error(
                        cloudFailure?.let { reason ->
                            "${cloudFailureMessage(reason)} Local Whisper model is not downloaded."
                        } ?: "Whisper model is not downloaded.",
                    ),
                )
                return
            }
            rawTranscript = resolution.transcript
        }
        if (!rawTranscript.isNullOrBlank()) {
            val cleaned = DictationTextTransform.apply(rawTranscript, dictationStyle, isPromptMode)
            send(
                SpeechState.FinalText(
                    text = cleaned.withInitialText(initialText),
                    rawText = rawTranscript.withInitialText(initialText),
                    usedLocalFallback = usedLocalFallback,
                ),
            )
        } else if (cloudFailure != null) {
            // Cloud failed and the local fallback heard nothing:
            // surface the cloud failure instead of dropping silently.
            send(SpeechState.Error(cloudFailureMessage(cloudFailure)))
        }
    }

    internal suspend fun resolveFallbackTranscript(session: DictationSession): FallbackResolution {
        if (!session.whisperInitialized) {
            if (!initializeWhisperOrFalse()) {
                return FallbackResolution(transcript = null, modelMissing = true)
            }
            // Recorded on the holder before transcribe runs, so
            // the caller's finally closes the engine even when
            // transcribe throws or is cancelled.
            session.whisperInitialized = true
        }
        val transcript = whisperInferencePort.transcribe(session.buffer.toFloatArray()).trim()
        return FallbackResolution(
            transcript = transcript.takeIf { it.isNotBlank() },
            modelMissing = false,
        )
    }
}

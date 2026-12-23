package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.ProvidedTranscriptionResult
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.application.port.inference.ProvidedTranscriptionPort
import com.browntowndev.enclave.application.port.inference.WhisperInferencePort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.takeWhile
import javax.inject.Inject

open class ListenToSpeechUseCase
    @Inject
    constructor(
        private val audioCapturePort: AudioCapturePort,
        private val whisperInferencePort: WhisperInferencePort,
        private val utilityModelFilePort: UtilityModelFilePort,
        private val clock: Clock,
        private val settingsPort: SettingsPort,
        private val providedTranscriptionPort: ProvidedTranscriptionPort,
    ) {
        /**
         * [isPromptMode] gates the cleanup transform (ENC-1157): the
         * chat input has no prompt mode today, so production callers
         * pass the default false and transcripts stay raw; prompt-mode
         * callers opt in explicitly at this seam.
         */
        open operator fun invoke(
            initialText: String = "",
            stopSignal: StateFlow<Boolean>,
            isPromptMode: Boolean = false,
        ): Flow<SpeechState> =
            channelFlow {
                send(SpeechState.ModelLoading)

                val capture = UtteranceCapture(clock.currentTimeMillis())

                try {
                    runUtteranceSession(
                        capture = capture,
                        stopSignal = stopSignal,
                        isPromptMode = isPromptMode,
                        initialText = initialText,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    send(SpeechState.Error(e.message ?: "Speech transcription failed."))
                } finally {
                    if (capture.whisperInitialized) {
                        whisperInferencePort.close()
                    }
                    trySend(SpeechState.Idle)
                }
            }

        /**
         * Runs one utterance session: local-model setup, audio capture, then final
         * transcription of the buffered samples. Returns early (after emitting the
         * blocking error) when the local model is missing or transcription fails;
         * ordinary exceptions propagate to the caller's error handling, with the
         * initialized flag on [capture] preserving the finally-close semantics.
         */
        private suspend fun ProducerScope<SpeechState>.runUtteranceSession(
            capture: UtteranceCapture,
            stopSignal: StateFlow<Boolean>,
            isPromptMode: Boolean,
            initialText: String,
        ) {
            val settings = settingsPort.settingsFlow.firstOrNull()
            val transcriptionMode = settings?.transcriptionMode ?: TranscriptionMode.LOCAL
            val dictationStyle = settings?.dictationStyle ?: DictationStyle.RAW

            if (transcriptionMode == TranscriptionMode.LOCAL) {
                if (!initLocalModel()) {
                    send(SpeechState.Error("Whisper model is not downloaded."))
                    return
                }
                capture.whisperInitialized = true
            }
            send(SpeechState.Listening(0f, clock.currentTimeMillis()))

            captureUtterance(
                capture = capture,
                stopSignal = stopSignal,
            )

            // Perform final transcription on the entire buffer.
            // Cloud mode (ENC-1157) transcribes the same buffered
            // utterance once; every cloud failure (signed-out,
            // unconfigured, entitlement, upstream) falls back
            // visibly to local Whisper on the identical samples.
            if (capture.buffer.isNotEmpty()) {
                send(SpeechState.Transcribing)
                val outcome =
                    transcribeBuffer(
                        samples = capture.buffer.toFloatArray(),
                        transcriptionMode = transcriptionMode,
                        capture = capture,
                    )
                if (outcome.errorMessage != null) {
                    send(SpeechState.Error(outcome.errorMessage))
                    return
                }
                emitFinalText(
                    outcome = outcome,
                    dictationStyle = dictationStyle,
                    isPromptMode = isPromptMode,
                    initialText = initialText,
                )
            }
        }

        /** Initializes local Whisper; returns false when the model file is not downloaded. */
        private suspend fun initLocalModel(): Boolean {
            val modelPath =
                utilityModelFilePort.resolveUtilityModelPath(UtilityType.WHISPER) ?: return false
            whisperInferencePort.initialize(modelPath)
            return true
        }

        /** Collects audio chunks into [capture] until silence finalizes the utterance or stop is signalled. */
        private suspend fun ProducerScope<SpeechState>.captureUtterance(
            capture: UtteranceCapture,
            stopSignal: StateFlow<Boolean>,
        ) {
            audioCapturePort
                .audioChunks()
                .takeWhile { capture.loopActive && !stopSignal.value }
                .collect { chunk ->
                    val now = clock.currentTimeMillis()
                    val energy =
                        capture.onChunk(
                            chunk = chunk,
                            now = now,
                        )
                    send(SpeechState.Listening(energy.rms, now))
                }
        }

        /**
         * Transcribes the buffered utterance: cloud first in CLOUD mode, falling back
         * visibly to local Whisper on the identical samples (initializing it lazily
         * when needed, with the model-missing error surfaced through the outcome).
         */
        private suspend fun transcribeBuffer(
            samples: FloatArray,
            transcriptionMode: TranscriptionMode,
            capture: UtteranceCapture,
        ): TranscriptionOutcome {
            var rawTranscript: String? = null
            var usedLocalFallback = false
            var cloudFailure: ProvidedTranscriptionResult? = null
            if (transcriptionMode == TranscriptionMode.CLOUD) {
                val cloudResult = providedTranscriptionPort.transcribe(WavEncoder.encode(samples))
                if (cloudResult is ProvidedTranscriptionResult.Success && cloudResult.text.isNotBlank()) {
                    rawTranscript = cloudResult.text.trim()
                } else {
                    cloudFailure = cloudResult
                    usedLocalFallback = true
                }
            }
            if (rawTranscript == null && !capture.whisperInitialized) {
                if (!initLocalModel()) {
                    return TranscriptionOutcome(
                        rawTranscript = null,
                        usedLocalFallback = usedLocalFallback,
                        errorMessage =
                            cloudFailure?.let { failure ->
                                "${cloudFailureMessage(failure)} Local Whisper model is not downloaded."
                            } ?: "Whisper model is not downloaded.",
                        initialized = false,
                    )
                }
                // Recorded on the capture immediately so the caller's finally
                // closes Whisper even if the local transcribe below throws.
                capture.whisperInitialized = true
            }
            if (rawTranscript == null) {
                val localTranscript = whisperInferencePort.transcribe(samples).trim()
                if (localTranscript.isNotBlank()) {
                    rawTranscript = localTranscript
                }
            }
            return TranscriptionOutcome(
                rawTranscript = rawTranscript,
                usedLocalFallback = usedLocalFallback,
                errorMessage = null,
                initialized = capture.whisperInitialized,
            )
        }

        /** Emits the cleaned final transcript when one was produced. */
        private suspend fun ProducerScope<SpeechState>.emitFinalText(
            outcome: TranscriptionOutcome,
            dictationStyle: DictationStyle,
            isPromptMode: Boolean,
            initialText: String,
        ) {
            val rawTranscript = outcome.rawTranscript
            if (!rawTranscript.isNullOrBlank()) {
                val cleaned =
                    DictationTextTransform.apply(rawTranscript, dictationStyle, isPromptMode)
                send(
                    SpeechState.FinalText(
                        text = cleaned.withInitialText(initialText),
                        rawText = rawTranscript.withInitialText(initialText),
                        usedLocalFallback = outcome.usedLocalFallback,
                    ),
                )
            }
        }

        /** Outcome of [transcribeBuffer]: transcript (when produced), fallback flag, blocking error, init state. */
        private data class TranscriptionOutcome(
            val rawTranscript: String?,
            val usedLocalFallback: Boolean,
            val errorMessage: String?,
            val initialized: Boolean,
        )

        /**
         * Accumulates one utterance's samples and tracks speech activity: recording
         * finalizes after the silence window with no speech (during speech, or from
         * the start when no speech ever became active).
         */
        private class UtteranceCapture(
            private val startTimeMs: Long,
        ) {
            val buffer = mutableListOf<Float>()

            /** Whether local Whisper was initialized this session (drives the finally-close). */
            var whisperInitialized = false

            var loopActive = true
                private set

            private var speechActive = false
            private var lastSpeechMs = 0L

            /** Folds one chunk into the buffer and returns its energy for the listening UI. */
            fun onChunk(
                chunk: FloatArray,
                now: Long,
            ): AudioEnergy {
                val energy = chunk.calculateEnergy()
                if (energy.hasSpeech) {
                    speechActive = true
                    lastSpeechMs = now
                }
                if (speechActive) {
                    buffer.append(chunk)
                    if (lastSpeechMs > 0L && now - lastSpeechMs > ListenToSpeechUseCase.SILENCE_FINALIZATION_MS) {
                        loopActive = false
                    }
                } else if (now - startTimeMs > ListenToSpeechUseCase.SILENCE_FINALIZATION_MS) {
                    loopActive = false
                }
                return energy
            }

            private fun FloatArray.calculateEnergy(): AudioEnergy {
                if (isEmpty()) return AudioEnergy(false, 0f)

                var absoluteSum = 0.0
                var squareSum = 0.0
                for (sample in this) {
                    val value = sample.toDouble()
                    absoluteSum += kotlin.math.abs(value)
                    squareSum += value * value
                }

                val averageAmplitude = absoluteSum / size
                val rootMeanSquare = kotlin.math.sqrt(squareSum / size)
                val hasSpeech =
                    averageAmplitude >= ListenToSpeechUseCase.SPEECH_AMPLITUDE_THRESHOLD ||
                        rootMeanSquare >= ListenToSpeechUseCase.SPEECH_RMS_THRESHOLD

                return AudioEnergy(hasSpeech, rootMeanSquare.toFloat())
            }

            data class AudioEnergy(
                val hasSpeech: Boolean,
                val rms: Float,
            )

            private fun MutableList<Float>.append(samples: FloatArray) {
                for (sample in samples) {
                    add(sample)
                }
            }
        }

        private fun cloudFailureMessage(result: ProvidedTranscriptionResult): String =
            when (result) {
                is ProvidedTranscriptionResult.Success -> "Cloud transcription returned no text."
                ProvidedTranscriptionResult.SignedOut -> "Cloud transcription needs you to sign in."
                ProvidedTranscriptionResult.Unauthenticated ->
                    "Cloud transcription session expired. Sign in again."
                ProvidedTranscriptionResult.RateLimited ->
                    "Cloud transcription is busy. Try again in a moment."
                is ProvidedTranscriptionResult.EntitlementRequired ->
                    "Cloud transcription needs a plan that includes it."
                ProvidedTranscriptionResult.AllowanceExhausted ->
                    "Cloud transcription allowance is used up for now."
                is ProvidedTranscriptionResult.Unavailable ->
                    "Cloud transcription is unavailable right now."
            }

        private fun String.withInitialText(initialText: String): String =
            when {
                initialText.isBlank() -> this
                isBlank() -> initialText.trim()
                else -> "${initialText.trim()} $this"
            }

        private companion object {
            const val SILENCE_FINALIZATION_MS = 10_000L
            const val SPEECH_AMPLITUDE_THRESHOLD = 0.015
            const val SPEECH_RMS_THRESHOLD = 0.02
        }
    }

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

                var initialized = false
                val utteranceBuffer = mutableListOf<Float>()
                var speechActive = false
                var lastSpeechMs = 0L
                val startTimeMs = clock.currentTimeMillis()
                var loopActive = true

                try {
                    val settings = settingsPort.settingsFlow.firstOrNull()
                    val transcriptionMode = settings?.transcriptionMode ?: TranscriptionMode.LOCAL
                    val dictationStyle = settings?.dictationStyle ?: DictationStyle.RAW

                    if (transcriptionMode == TranscriptionMode.LOCAL) {
                        val modelPath =
                            utilityModelFilePort.resolveUtilityModelPath(UtilityType.WHISPER)
                        if (modelPath == null) {
                            send(SpeechState.Error("Whisper model is not downloaded."))
                            return@channelFlow
                        }
                        whisperInferencePort.initialize(modelPath)
                        initialized = true
                    }
                    send(SpeechState.Listening(0f, clock.currentTimeMillis()))

                    audioCapturePort
                        .audioChunks()
                        .takeWhile { loopActive && !stopSignal.value }
                        .collect { chunk ->
                            val now = clock.currentTimeMillis()
                            val energy = chunk.calculateEnergy()

                            send(SpeechState.Listening(energy.rms, now))

                            if (energy.hasSpeech) {
                                speechActive = true
                                lastSpeechMs = now
                            }

                            if (speechActive) {
                                utteranceBuffer.append(chunk)

                                if (lastSpeechMs > 0L && now - lastSpeechMs > SILENCE_FINALIZATION_MS) {
                                    loopActive = false
                                }
                            } else if (now - startTimeMs > SILENCE_FINALIZATION_MS) {
                                loopActive = false
                            }
                        }

                    // Perform final transcription on the entire buffer.
                    // Cloud mode (ENC-1157) transcribes the same buffered
                    // utterance once; every cloud failure (signed-out,
                    // unconfigured, entitlement, upstream) falls back
                    // visibly to local Whisper on the identical samples.
                    if (utteranceBuffer.isNotEmpty()) {
                        send(SpeechState.Transcribing)
                        val samples = utteranceBuffer.toFloatArray()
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
                        if (rawTranscript == null) {
                            if (!initialized) {
                                val modelPath =
                                    utilityModelFilePort.resolveUtilityModelPath(UtilityType.WHISPER)
                                if (modelPath == null) {
                                    send(
                                        SpeechState.Error(
                                            cloudFailure?.let { failure ->
                                                "${cloudFailureMessage(failure)} Local Whisper model is not downloaded."
                                            } ?: "Whisper model is not downloaded.",
                                        ),
                                    )
                                    return@channelFlow
                                }
                                whisperInferencePort.initialize(modelPath)
                                initialized = true
                            }
                            val localTranscript = whisperInferencePort.transcribe(samples).trim()
                            if (localTranscript.isNotBlank()) {
                                rawTranscript = localTranscript
                            }
                        }
                        if (!rawTranscript.isNullOrBlank()) {
                            val cleaned =
                                DictationTextTransform.apply(rawTranscript, dictationStyle, isPromptMode)
                            send(
                                SpeechState.FinalText(
                                    text = cleaned.withInitialText(initialText),
                                    rawText = rawTranscript.withInitialText(initialText),
                                    usedLocalFallback = usedLocalFallback,
                                ),
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    send(SpeechState.Error(e.message ?: "Speech transcription failed."))
                } finally {
                    if (initialized) {
                        whisperInferencePort.close()
                    }
                    trySend(SpeechState.Idle)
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
            val hasSpeech = averageAmplitude >= SPEECH_AMPLITUDE_THRESHOLD || rootMeanSquare >= SPEECH_RMS_THRESHOLD

            return AudioEnergy(hasSpeech, rootMeanSquare.toFloat())
        }

        private data class AudioEnergy(
            val hasSpeech: Boolean,
            val rms: Float,
        )

        private fun MutableList<Float>.append(samples: FloatArray) {
            for (sample in samples) {
                add(sample)
            }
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

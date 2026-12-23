package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.application.port.inference.WhisperInferencePort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

open class ListenToSpeechUseCase
    @Inject
    constructor(
        private val audioCapturePort: AudioCapturePort,
        private val whisperInferencePort: WhisperInferencePort,
        private val utilityModelFilePort: UtilityModelFilePort,
        private val clock: Clock,
        private val settingsPort: SettingsPort,
        private val streamingSttPort: StreamingSttPort,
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

                val session = DictationSession()

                try {
                    val dictationSettings = resolveDictationSettings()
                    val dictationStyle = dictationSettings.style
                    val isCloud = dictationSettings.mode == TranscriptionMode.CLOUD

                    if (!isCloud) {
                        if (!initializeLocalModeOrReportError(session)) {
                            return@channelFlow
                        }
                    }
                    send(SpeechState.Listening(0f, clock.currentTimeMillis()))

                    // ENC-1166: cloud dictation streams the captured
                    // samples to the speech relay while speaking,
                    // surfacing cumulative partials live. The SAME
                    // samples stay buffered in memory so any relay
                    // failure before a final transcript (network,
                    // auth, quota, provider) falls back to local
                    // Whisper on identical audio; the buffer is
                    // discarded when the flow completes either way
                    // and is never persisted.
                    val (relayAudio, relayJob) = startRelaySession(isCloud, session)

                    captureUtterance(stopSignal, session, relayAudio)

                    // End of capture finishes the relay turn; awaiting
                    // its settlement is deadline-bounded so a hung
                    // upstream falls back locally instead of pinning
                    // the UI in Transcribing.
                    relayAudio?.close()
                    awaitRelaySettlement(relayJob, session)

                    finishCapturedUtterance(
                        session = session,
                        isCloud = isCloud,
                        dictationStyle = dictationStyle,
                        isPromptMode = isPromptMode,
                        initialText = initialText,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    send(SpeechState.Error(e.message ?: "Speech transcription failed."))
                } finally {
                    if (session.whisperInitialized) {
                        whisperInferencePort.close()
                    }
                    trySend(SpeechState.Idle)
                }
            }

        private suspend fun resolveDictationSettings(): DictationPrefs {
            val settings = settingsPort.settingsFlow.firstOrNull()
            return DictationPrefs(
                mode = settings?.transcriptionMode ?: TranscriptionMode.LOCAL,
                style = settings?.dictationStyle ?: DictationStyle.RAW,
            )
        }

        /**
         * Opens the relay audio channel + collection job in cloud
         * mode; both null in local mode (no session, no partials).
         */
        private fun ProducerScope<SpeechState>.startRelaySession(
            isCloud: Boolean,
            session: DictationSession,
        ): Pair<Channel<FloatArray>?, Job?> {
            val channel = if (isCloud) Channel<FloatArray>(Channel.UNLIMITED) else null
            return channel to channel?.let { launchRelayCollection(it, session) }
        }

        private suspend fun ProducerScope<SpeechState>.initializeLocalModeOrReportError(
            session: DictationSession,
        ): Boolean {
            if (!initializeWhisperOrFalse()) {
                send(SpeechState.Error("Whisper model is not downloaded."))
                return false
            }
            session.whisperInitialized = true
            return true
        }

        private suspend fun initializeWhisperOrFalse(): Boolean {
            val modelPath = utilityModelFilePort.resolveUtilityModelPath(UtilityType.WHISPER) ?: return false
            whisperInferencePort.initialize(modelPath)
            return true
        }

        private suspend fun ProducerScope<SpeechState>.captureUtterance(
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

        private fun shouldFinalize(
            speechActive: Boolean,
            lastSpeechMs: Long,
            startTimeMs: Long,
            nowMs: Long,
        ): Boolean =
            if (speechActive) {
                lastSpeechMs > 0L && nowMs - lastSpeechMs > SILENCE_FINALIZATION_MS
            } else {
                nowMs - startTimeMs > SILENCE_FINALIZATION_MS
            }

        private fun ProducerScope<SpeechState>.launchRelayCollection(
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

        /**
         * Waits for the relay collection to settle after capture +
         * finish, bounded by [RELAY_FINAL_TIMEOUT_MS]; on expiry the
         * job is cancelled (the client sends its cancel frame via
         * awaitClose) and the session records [StreamingSttFailure.TIMEOUT]
         * so the caller falls back to local Whisper.
         */
        private suspend fun awaitRelaySettlement(
            relayJob: Job?,
            session: DictationSession,
        ) {
            if (relayJob == null) return
            val completed =
                withTimeoutOrNull(RELAY_FINAL_TIMEOUT_MS) {
                    relayJob.join()
                    true
                } == true
            if (!completed) {
                if (session.relay.finalText == null && session.relay.failureReason == null) {
                    session.relay.failureReason = StreamingSttFailure.TIMEOUT
                }
                relayJob.cancel()
            }
        }

        private suspend fun ProducerScope<SpeechState>.finishCapturedUtterance(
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
        private suspend fun ProducerScope<SpeechState>.finishUtterance(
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

        private suspend fun resolveFallbackTranscript(session: DictationSession): FallbackResolution {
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

        private fun cloudFailureMessage(failure: StreamingSttFailure): String =
            when (failure) {
                StreamingSttFailure.SIGNED_OUT -> "Cloud transcription needs you to sign in."
                StreamingSttFailure.UNAUTHENTICATED -> "Cloud transcription session expired. Sign in again."
                StreamingSttFailure.RATE_LIMITED, StreamingSttFailure.PROVIDER_RATE_LIMITED ->
                    "Cloud transcription is busy. Try again in a moment."

                StreamingSttFailure.ENTITLEMENT_REQUIRED ->
                    "Cloud transcription needs a plan that includes it."

                StreamingSttFailure.ALLOWANCE_EXHAUSTED ->
                    "Cloud transcription allowance is used up for now."

                StreamingSttFailure.EMPTY_TRANSCRIPT -> "Cloud transcription returned no text."
                StreamingSttFailure.CREDENTIAL_NOT_FOUND,
                StreamingSttFailure.CLOUD_UNCONFIGURED,
                StreamingSttFailure.PROTOCOL,
                StreamingSttFailure.PROTOCOL_TIMEOUT,
                StreamingSttFailure.PROVIDER_UNAVAILABLE,
                StreamingSttFailure.PROVIDER_INVALID,
                StreamingSttFailure.INTERNAL,
                StreamingSttFailure.NETWORK_ERROR,
                StreamingSttFailure.UNAVAILABLE,
                StreamingSttFailure.CREDENTIAL_RESOLUTION_FAILED,
                StreamingSttFailure.TIMEOUT,
                -> "Cloud transcription is unavailable right now."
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

        private data class DictationPrefs(
            val mode: TranscriptionMode,
            val style: DictationStyle,
        )

        /**
         * Per-invocation dictation state (ENC-1166 review): the sample
         * buffer, the whisper lifecycle flag (set the moment the
         * engine initializes so the caller's finally always closes
         * it), and the relay outcome shared between the capture loop
         * and the relay collection job.
         */
        private class DictationSession {
            val buffer = mutableListOf<Float>()
            var whisperInitialized = false
            val relay = RelayOutcome()

            /**
             * Retains one speech chunk for local fallback (capped at
             * the relay's 600 s audio bound) and forwards the same
             * samples to the relay until it settles terminally.
             */
            fun recordChunk(
                chunk: FloatArray,
                relayAudio: Channel<FloatArray>?,
            ) {
                if (buffer.size < MAX_UTTERANCE_SAMPLES) {
                    for (sample in chunk) {
                        buffer.add(sample)
                    }
                }
                if (!relay.isTerminal) {
                    relayAudio?.trySend(chunk)
                }
            }
        }

        private class RelayOutcome {
            var finalText: String? = null
            var failureReason: StreamingSttFailure? = null
            private val partialSeen = AtomicBoolean(false)

            val hasPartial: Boolean
                get() = partialSeen.get()

            /** A terminal relay event landed; stop feeding the session. */
            val isTerminal: Boolean
                get() = finalText != null || failureReason != null

            fun onPartial() {
                partialSeen.set(true)
            }
        }

        private data class FallbackResolution(
            val transcript: String?,
            val modelMissing: Boolean,
        )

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

            /** Relay session audio cap: 600 s x 16 kHz (`relay/src/session.ts`). */
            const val MAX_UTTERANCE_SAMPLES = 600 * 16_000

            /** Post-finish bound on awaiting the relay final before local fallback. */
            const val RELAY_FINAL_TIMEOUT_MS = 30_000L
        }
    }

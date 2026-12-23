package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.application.port.inference.StreamingSttPort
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
        private val pipeline =
            ListenToSpeechPipeline(
                audioCapturePort = audioCapturePort,
                whisperInferencePort = whisperInferencePort,
                utilityModelFilePort = utilityModelFilePort,
                clock = clock,
                streamingSttPort = streamingSttPort,
            )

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
                        if (!with(pipeline) { initializeLocalModeOrReportError(session) }) {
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
                    val (relayAudio, relayJob) =
                        with(pipeline) { startRelaySession(isCloud, session) }

                    with(pipeline) { captureUtterance(stopSignal, session, relayAudio) }

                    // End of capture finishes the relay turn; awaiting
                    // its settlement is deadline-bounded so a hung
                    // upstream falls back locally instead of pinning
                    // the UI in Transcribing.
                    relayAudio?.close()
                    awaitRelaySettlement(relayJob, session)

                    with(pipeline) {
                        finishCapturedUtterance(
                            session = session,
                            isCloud = isCloud,
                            dictationStyle = dictationStyle,
                            isPromptMode = isPromptMode,
                            initialText = initialText,
                        )
                    }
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

    }

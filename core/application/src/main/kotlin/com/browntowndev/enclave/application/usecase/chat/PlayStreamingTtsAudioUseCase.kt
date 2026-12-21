package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.TtsAudioChunk
import com.browntowndev.enclave.application.port.inference.TtsServiceFactoryPort
import com.browntowndev.enclave.application.port.media.AudioPlayerPort
import com.browntowndev.enclave.application.port.media.StreamingAudioConfig
import com.browntowndev.enclave.application.port.media.StreamingAudioPlayerPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

/**
 * Use case for playing TTS audio with streaming support for low latency.
 *
 * This use case orchestrates TTS playback, using streaming for providers that support it
 * (xAI, OpenAI) and falling back to batch mode for providers that don't (Google).
 *
 * Streaming enables audio to begin playing as soon as the first chunks arrive rather than
 * waiting for the complete audio file to be generated, significantly reducing time-to-first-audio.
 */
class PlayStreamingTtsAudioUseCase
    @Inject
    constructor(
        private val resolveAssignedModelSelectionUseCase: ResolveAssignedModelSelectionUseCase,
        private val ttsServiceFactory: TtsServiceFactoryPort,
        private val streamingAudioPlayer: StreamingAudioPlayerPort,
        private val audioPlayer: AudioPlayerPort,
        private val apiKeyProvider: ApiKeyProviderPort,
    ) {
        /**
         * Synthesizes and plays TTS audio, using streaming when available for lower latency.
         *
         * Returns a [Flow] that emits playback status events:
         * - [StreamingPlaybackStatus.Initializing] when setting up the audio player
         * - [StreamingPlaybackStatus.Playing] when audio chunks are being received and played (streaming)
         *   or when batch playback has started (fallback)
         * - [StreamingPlaybackStatus.Completed] when playback is finished successfully
         * - [StreamingPlaybackStatus.Error] if an error occurs during streaming or playback
         *
         * @param text The text to synthesize into speech.
         * @return A [Flow] of [StreamingPlaybackStatus] representing the playback lifecycle.
         */
        operator fun invoke(text: String): Flow<StreamingPlaybackStatus> =
            flow {
                try {
                    emit(StreamingPlaybackStatus.Initializing)

                    val selection =
                        resolveAssignedModelSelectionUseCase(ModelType.TTS)
                    if (selection == null) {
                        val failure = IllegalStateException("No TTS provider assigned.")
                        streamingAudioPlayer.stop()
                        emit(StreamingPlaybackStatus.Error(failure.message.orEmpty(), failure))
                        return@flow
                    }

                    val ttsAsset =
                        selection.ttsAsset
                    if (ttsAsset == null) {
                        val failure = IllegalStateException("Assigned TTS model selection is invalid.")
                        streamingAudioPlayer.stop()
                        emit(StreamingPlaybackStatus.Error(failure.message.orEmpty(), failure))
                        return@flow
                    }

                    // Provided TTS (ENC-1158) has no user credential: the
                    // server holds the upstream key and the client sends
                    // the signed-in ID token instead.
                    val apiKey =
                        if (ProvidedTtsAsset.isProvidedTts(ttsAsset)) {
                            ""
                        } else {
                            apiKeyProvider.getApiKey(ttsAsset.credentialAlias)
                        }
                    if (apiKey == null) {
                        val failure =
                            IllegalStateException("API key not found for TTS provider: ${ttsAsset.displayName}")
                        streamingAudioPlayer.stop()
                        emit(StreamingPlaybackStatus.Error(failure.message.orEmpty(), failure))
                        return@flow
                    }

                    val streamingService =
                        ttsServiceFactory.createStreaming(
                            provider = ttsAsset.provider,
                            apiKey = apiKey,
                            baseUrl = ttsAsset.baseUrl,
                        )

                    if (streamingService != null) {
                        // Provider supports streaming — use low-latency streaming path.
                        // The initialized player must be stopped when the stream is
                        // cancelled or fails with an Error, not only on ordinary
                        // Exception/Error-chunk paths; stop() is a plain
                        // non-suspend fun and is safe from a cancelled coroutine.
                        try {
                            streamingAudioPlayer.initialize(StreamingAudioConfig.PCM_16_24KHZ_MONO)
                            emit(StreamingPlaybackStatus.Playing)

                            var hasError = false
                            var hasStartedPlayback = false

                            streamingService
                                .synthesizeSpeechStreaming(
                                    text = text,
                                    voice = ttsAsset.voiceName,
                                    modelId = ttsAsset.modelName,
                                ).collect { chunk ->
                                    when (chunk) {
                                        is TtsAudioChunk.Data -> {
                                            streamingAudioPlayer.enqueueChunk(chunk.bytes)
                                            if (!hasStartedPlayback) {
                                                streamingAudioPlayer.startPlayback()
                                                hasStartedPlayback = true
                                            }
                                        }

                                        is TtsAudioChunk.Done -> {
                                        }

                                        is TtsAudioChunk.Error -> {
                                            streamingAudioPlayer.stop()
                                            hasError = true
                                            emit(StreamingPlaybackStatus.Error(chunk.message, chunk.cause))
                                            return@collect
                                        }
                                    }
                                }

                            if (!hasError) {
                                emit(StreamingPlaybackStatus.Completed)
                            }
                        } catch (e: CancellationException) {
                            streamingAudioPlayer.stop()
                            throw e
                        } catch (e: Error) {
                            streamingAudioPlayer.stop()
                            throw e
                        }
                    } else {
                        // Provider doesn't support streaming — fall back to batch mode
                        emit(StreamingPlaybackStatus.Playing)

                        val ttsService =
                            ttsServiceFactory.create(
                                provider = ttsAsset.provider,
                                apiKey = apiKey,
                                baseUrl = ttsAsset.baseUrl,
                            )

                        val audioBytes =
                            ttsService
                                .synthesizeSpeech(
                                    text = text,
                                    voice = ttsAsset.voiceName,
                                    modelId = ttsAsset.modelName,
                                ).getOrThrow()

                        // Batch playback blocks until MediaPlayer completes.
                        // After playback, the use case emits Completed and the ViewModel
                        // calls stop(). The stop() is safe — AndroidAudioPlayer.stop()
                        // handles a null MediaPlayer gracefully.
                        audioPlayer.playAudio(audioBytes)

                        emit(StreamingPlaybackStatus.Completed)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    streamingAudioPlayer.stop()
                    emit(StreamingPlaybackStatus.Error(e.message ?: "Unknown error", e))
                }
            }

        /**
         * Stops any currently playing audio (streaming or batch).
         */
        fun stop() {
            streamingAudioPlayer.stop()
            audioPlayer.stop()
        }
    }

/**
 * Represents the status of a streaming TTS playback session.
 */
sealed class StreamingPlaybackStatus {
    /**
     * Initializing the audio player and connecting to the streaming service.
     */
    data object Initializing : StreamingPlaybackStatus()

    /**
     * Audio is being played (either streaming or batch).
     */
    data object Playing : StreamingPlaybackStatus()

    /**
     * Playback completed successfully.
     */
    data object Completed : StreamingPlaybackStatus()

    /**
     * An error occurred during streaming or playback.
     */
    data class Error(
        val message: String,
        val cause: Throwable? = null,
    ) : StreamingPlaybackStatus()
}

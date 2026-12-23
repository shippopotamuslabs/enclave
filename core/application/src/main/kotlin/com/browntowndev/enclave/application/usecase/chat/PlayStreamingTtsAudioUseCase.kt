package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.security.resolveTtsCredential
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.TtsAudioChunk
import com.browntowndev.enclave.application.port.inference.StreamingTtsServicePort
import com.browntowndev.enclave.application.port.inference.TtsServiceFactoryPort
import com.browntowndev.enclave.application.port.media.AudioPlayerPort
import com.browntowndev.enclave.application.port.media.StreamingAudioConfig
import com.browntowndev.enclave.application.port.media.StreamingAudioPlayerPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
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

                    when (val resolution = resolveTtsContext()) {
                        is TtsContextResolution.Failed -> {
                            streamingAudioPlayer.stop()
                            emit(StreamingPlaybackStatus.Error(resolution.failure.message.orEmpty(), resolution.failure))
                        }

                        is TtsContextResolution.Ready ->
                            playWithContext(
                                context = resolution.context,
                                text = text,
                            )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    streamingAudioPlayer.stop()
                    emit(StreamingPlaybackStatus.Error(e.message ?: "Unknown error", e))
                }
            }

        /** Resolved playback inputs: the assigned TTS asset and its credential. */
        private data class TtsContext(
            val asset: TtsProviderAsset,
            val credential: TtsCredential,
        )

        /** Outcome of resolving [TtsContext]: ready inputs or the blocking failure. */
        private sealed interface TtsContextResolution {
            data class Ready(
                val context: TtsContext,
            ) : TtsContextResolution

            data class Failed(
                val failure: IllegalStateException,
            ) : TtsContextResolution
        }

        /** Resolves the assigned TTS asset and its API key, or the failure that blocks playback. */
        private suspend fun resolveTtsContext(): TtsContextResolution {
            val selection =
                resolveAssignedModelSelectionUseCase(ModelType.TTS)
                    ?: return TtsContextResolution.Failed(IllegalStateException("No TTS provider assigned."))
            val ttsAsset =
                selection.ttsAsset
                    ?: return TtsContextResolution.Failed(
                        IllegalStateException("Assigned TTS model selection is invalid."),
                    )
            // ENC-1168: persisted fal TTS assignments resolve typed-
            // unavailable here instead of throwing in the TTS factory.
            if (ttsAsset.provider == ApiProvider.FAL) {
                return TtsContextResolution.Failed(
                    IllegalStateException("fal.ai TTS is unavailable: direct fal speech was removed (ENC-1168)."),
                )
            }
            val credential =
                apiKeyProvider.resolveTtsCredential(ttsAsset.provider, ttsAsset.credentialAlias)
                    ?: return TtsContextResolution.Failed(
                        IllegalStateException("API key not found for TTS provider: ${ttsAsset.displayName}"),
                    )
            return TtsContextResolution.Ready(
                TtsContext(asset = ttsAsset, credential = credential),
            )
        }

        /** Plays [context] through the streaming path when supported, else the batch path. */
        private suspend fun FlowCollector<StreamingPlaybackStatus>.playWithContext(
            context: TtsContext,
            text: String,
        ) {
            val streamingService =
                ttsServiceFactory.createStreaming(
                    provider = context.asset.provider,
                    credential = context.credential,
                    baseUrl = context.asset.baseUrl,
                )
            if (streamingService != null) {
                playStreaming(
                    service = streamingService,
                    context = context,
                    text = text,
                )
            } else {
                playBatch(
                    context = context,
                    text = text,
                )
            }
        }

        /**
         * Streaming playback: initializes the player and forwards chunks as they arrive.
         * The initialized player must be stopped when the stream is cancelled or fails with an
         * Error, not only on ordinary Exception/Error-chunk paths; stop() is a plain
         * non-suspend fun and is safe from a cancelled coroutine.
         */
        private suspend fun FlowCollector<StreamingPlaybackStatus>.playStreaming(
            service: StreamingTtsServicePort,
            context: TtsContext,
            text: String,
        ) {
            try {
                streamingAudioPlayer.initialize(StreamingAudioConfig.PCM_16_24KHZ_MONO)
                emit(StreamingPlaybackStatus.Playing)

                val playbackState = StreamingPlaybackState()
                service
                    .synthesizeSpeechStreaming(
                        text = text,
                        voice = context.asset.voiceName,
                        modelId = context.asset.modelName,
                    ).collect { chunk ->
                        playbackState.handleChunk(
                            chunk = chunk,
                            player = streamingAudioPlayer,
                            onError = { message, cause -> emit(StreamingPlaybackStatus.Error(message, cause)) },
                        )
                    }

                if (!playbackState.hasError) {
                    emit(StreamingPlaybackStatus.Completed)
                }
            } catch (e: CancellationException) {
                streamingAudioPlayer.stop()
                throw e
            } catch (e: Error) {
                streamingAudioPlayer.stop()
                throw e
            }
        }

        /** Applies one streaming chunk: plays data (starting playback once), stops and reports errors. */
        private suspend fun StreamingPlaybackState.handleChunk(
            chunk: TtsAudioChunk,
            player: StreamingAudioPlayerPort,
            onError: suspend (message: String, cause: Throwable?) -> Unit,
        ) {
            when (chunk) {
                is TtsAudioChunk.Data -> {
                    player.enqueueChunk(chunk.bytes)
                    if (!hasStartedPlayback) {
                        player.startPlayback()
                        hasStartedPlayback = true
                    }
                }

                is TtsAudioChunk.Done -> Unit

                is TtsAudioChunk.Error -> {
                    player.stop()
                    hasError = true
                    onError(chunk.message, chunk.cause)
                }
            }
        }

        /** Per-stream flags: an error was emitted, and playback has started. */
        private class StreamingPlaybackState {
            var hasError = false
            var hasStartedPlayback = false
        }

        /** Batch playback fallback: synthesizes the full audio, then plays it to completion. */
        private suspend fun FlowCollector<StreamingPlaybackStatus>.playBatch(
            context: TtsContext,
            text: String,
        ) {
            // Provider doesn't support streaming — fall back to batch mode
            emit(StreamingPlaybackStatus.Playing)

            val ttsService =
                ttsServiceFactory.create(
                    provider = context.asset.provider,
                    credential = context.credential,
                    baseUrl = context.asset.baseUrl,
                )

            val audioBytes =
                ttsService
                    .synthesizeSpeech(
                        text = text,
                        voice = context.asset.voiceName,
                        modelId = context.asset.modelName,
                    ).getOrThrow()

            // Batch playback blocks until MediaPlayer completes.
            // After playback, the use case emits Completed and the ViewModel
            // calls stop(). The stop() is safe — AndroidAudioPlayer.stop()
            // handles a null MediaPlayer gracefully.
            audioPlayer.playAudio(audioBytes)

            emit(StreamingPlaybackStatus.Completed)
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

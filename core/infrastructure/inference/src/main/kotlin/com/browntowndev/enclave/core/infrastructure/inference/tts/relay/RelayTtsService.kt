package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import com.browntowndev.enclave.application.port.inference.StreamingTtsServicePort
import com.browntowndev.enclave.application.port.inference.TtsServicePort
import com.browntowndev.enclave.core.infrastructure.inference.tts.GeminiPcmWav
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.error.InferenceException
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.TtsAudioChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Speech-relay TTS service backing all cloud TTS providers (`PROVIDED`,
 * `XAI`, `OPENAI`, `GOOGLE`) behind both TTS ports.
 *
 * Streaming decodes MP3 chunks to 24 kHz PCM (or forwards `pcm16_24k`
 * chunks directly without decoding); batch collects MP3 whole (or wraps
 * `pcm16_24k` in a RIFF/WAV header). Optional [modelId] is forwarded in
 * the `start` frame for the relay to pass to the vault-resolved provider.
 * Failures surface as typed [InferenceException] causes.
 */
internal class RelayTtsService(
    private val provider: ApiProvider,
    private val credential: TtsCredential,
    private val client: RelayTtsClient,
    private val logger: LoggingPort,
    private val resolver: RelayTtsCredentialResolver = DefaultRelayTtsCredentialResolver,
    private val decoderFactory: () -> Mp3ToPcmDecoder = { MediaCodecMp3ToPcmDecoder() },
) : StreamingTtsServicePort, TtsServicePort {
    @Suppress("SwallowedException")
    override fun synthesizeSpeechStreaming(
        text: String,
        voice: String,
        modelId: String?,
    ): Flow<TtsAudioChunk> =
        flow {
            val request =
                try {
                    validateRelayTtsRequest(
                        resolver,
                        RelayTtsInput(provider, credential, text, voice, modelId),
                    )
                } catch (e: InferenceException) {
                    emit(TtsAudioChunk.Error(e.message ?: "Relay TTS request failed", e))
                    return@flow
                }
            var format = TtsAudioFormat.MP3
            val decoder = decoderFactory()
            try {
                try {
                    relayFlow(text, request).collect { event ->
                        if (event is RelayEvent.Ready) {
                            format = event.format
                        } else if (!emitStreamEvent(event, format, decoder)) {
                            throw TerminalAbortException()
                        }
                    }
                } catch (e: TerminalAbortException) {
                    // Terminal chunk already emitted; complete normally.
                }
            } finally {
                decoder.release()
            }
        }.flowOn(Dispatchers.IO)

    override suspend fun synthesizeSpeech(
        text: String,
        voice: String,
        modelId: String?,
    ): Result<ByteArray> =
        try {
            val request =
                validateRelayTtsRequest(
                    resolver,
                    RelayTtsInput(provider, credential, text, voice, modelId),
                )
            withContext(Dispatchers.IO) { collectBatch(text, request) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.debug(TAG, "Relay batch TTS failed provider=$provider")
            Result.failure(e)
        }

    private suspend fun collectBatch(
        text: String,
        request: RelayTtsRequest,
    ): Result<ByteArray> {
        val audio = ByteArrayOutputStream()
        var format: TtsAudioFormat? = null
        var failure: InferenceException? = null
        relayFlow(text, request).collect { event ->
            when (event) {
                is RelayEvent.Ready ->
                    if (format == null) {
                        format = event.format
                    } else if (failure == null) {
                        failure = SpeechRelayException.ProtocolFailure("duplicate_ready")
                    }
                is RelayEvent.Audio ->
                    if (audio.size() + event.audioChunk.size > RelayTtsProtocol.MAX_AUDIO_BYTES) {
                        failure = SpeechRelayException.ProtocolFailure("audio_too_large")
                    } else {
                        audio.write(event.audioChunk)
                    }
                RelayEvent.Done -> Unit
                is RelayEvent.Failed -> failure = event.error
            }
        }
        failure?.let { return Result.failure(it) }
        val bytes = audio.toByteArray()
        return Result.success(
            if (format == TtsAudioFormat.PCM16_24K) GeminiPcmWav.wrapPcmInWav(bytes) else bytes,
        )
    }

    private suspend fun FlowCollector<TtsAudioChunk>.emitStreamEvent(
        event: RelayEvent,
        format: TtsAudioFormat,
        decoder: Mp3ToPcmDecoder,
    ): Boolean =
        when (event) {
            is RelayEvent.Ready -> true
            is RelayEvent.Audio ->
                if (format == TtsAudioFormat.PCM16_24K) {
                    if (event.audioChunk.isNotEmpty()) emit(TtsAudioChunk.Data(event.audioChunk))
                    true
                } else {
                    emitDecoded(event.audioChunk, decoder)
                }
            RelayEvent.Done ->
                if (format == TtsAudioFormat.PCM16_24K) {
                    emit(TtsAudioChunk.Done)
                    false
                } else {
                    emitFlushed(decoder)
                }
            is RelayEvent.Failed -> {
                logger.debug(TAG, "Relay streaming TTS failed provider=$provider stage=stream")
                emit(TtsAudioChunk.Error(event.error.message ?: "Relay TTS failed", event.error))
                false
            }
        }

    private suspend fun FlowCollector<TtsAudioChunk>.emitDecoded(
        mp3Chunk: ByteArray,
        decoder: Mp3ToPcmDecoder,
    ): Boolean {
        val pcm = runDecoderGuarded(failureReason = "decode_failed") { decoder.decode(mp3Chunk) } ?: return false
        if (pcm.isNotEmpty()) {
            emit(TtsAudioChunk.Data(pcm))
        }
        return true
    }

    private suspend fun FlowCollector<TtsAudioChunk>.emitFlushed(decoder: Mp3ToPcmDecoder): Boolean {
        val tail = runDecoderGuarded(failureReason = "decode_flush_failed") { decoder.flush() } ?: return false
        if (tail.isNotEmpty()) {
            emit(TtsAudioChunk.Data(tail))
        }
        emit(TtsAudioChunk.Done)
        return false
    }

    /**
     * The one decoder guard (ENC-1167): runs [operation], converts any
     * failure into a single [TtsAudioChunk.Error] carrying a
     * [SpeechRelayException.ProtocolFailure] with [failureReason], and
     * returns null so callers terminate the stream without Done.
     */
    private suspend fun FlowCollector<TtsAudioChunk>.runDecoderGuarded(
        failureReason: String,
        operation: () -> ByteArray,
    ): ByteArray? =
        try {
            operation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = SpeechRelayException.ProtocolFailure(failureReason, e)
            logger.debug(TAG, "Relay streaming TTS failed provider=$provider stage=decode")
            emit(TtsAudioChunk.Error(error.message ?: "Relay TTS decode failed", error))
            null
        }

    /**
     * One relay session as a flow; terminal event is always last, then completion.
     *
     * The hand-off channel is deliberately [Channel.UNLIMITED]: the
     * relay produces MP3 at generation pace while decode/playback
     * consume at realtime pace, so any finite buffer silently drops
     * audio (corrupting the MP3) or the terminal event itself. The
     * bound is the utterance: text is capped by the relay validation
     * and the session ends at `done`, so buffered audio is
     * proportional to one utterance, never an open-ended stream.
     * Terminal callbacks `trySend` before closing, so the terminal
     * event is always delivered ahead of completion; a failed audio
     * `trySend` can only mean collection has ended, in which case
     * dropping is correct (the session is being torn down). Cancelling
     * collection cancels the relay handle in `finally`.
     */
    private fun relayFlow(
        text: String,
        request: RelayTtsRequest,
    ): Flow<RelayEvent> =
        flow {
            val channel = Channel<RelayEvent>(capacity = Channel.UNLIMITED)
            var handle: RelayTtsHandle? = null
            try {
                handle =
                    client.synthesize(
                        sessionRequest =
                            RelayTtsSessionRequest(
                                text = text,
                                voice = request.voice,
                                credentialId = request.credentialId,
                                model = request.model,
                            ),
                        callbacks =
                            RelayTtsCallbacks(
                                onReady = { format -> channel.trySend(RelayEvent.Ready(format)) },
                                onAudio = { chunk -> channel.trySend(RelayEvent.Audio(chunk)) },
                                onDone = {
                                    channel.trySend(RelayEvent.Done)
                                    channel.close()
                                },
                                onError = { error ->
                                    channel.trySend(RelayEvent.Failed(error))
                                    channel.close()
                                },
                            ),
                    )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Pre-socket failures (token fetch, connect) never
                // escape the streaming flow raw: they are typed by
                // mapRelayPreSocketFailure and delivered as Failed.
                channel.trySend(RelayEvent.Failed(mapRelayPreSocketFailure(e)))
                channel.close()
            }
            try {
                for (event in channel) {
                    emit(event)
                }
            } finally {
                handle?.cancel()
            }
        }

    private sealed interface RelayEvent {
        data class Ready(val format: TtsAudioFormat) : RelayEvent

        data class Audio(val audioChunk: ByteArray) : RelayEvent

        data object Done : RelayEvent

        data class Failed(val error: InferenceException) : RelayEvent
    }

    private companion object {
        const val TAG = "RelayTtsService"
    }
}

/** Control-flow abort: unwinds relay collection after a terminal chunk. Never escapes the service. */
private class TerminalAbortException : Exception()

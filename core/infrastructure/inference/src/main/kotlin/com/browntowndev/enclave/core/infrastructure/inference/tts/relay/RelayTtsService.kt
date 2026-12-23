package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import com.browntowndev.enclave.application.port.inference.StreamingTtsServicePort
import com.browntowndev.enclave.application.port.inference.TtsServicePort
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
 * Speech-relay TTS service (ENC-1167): the [ApiProvider.PROVIDED] and
 * vaulted-[ApiProvider.XAI] implementation behind both TTS ports,
 * replacing the one-shot `providedTts` function path and the direct
 * xAI WebSocket synthesis paths.
 *
 * Streaming ([synthesizeSpeechStreaming]) decodes the relay's MP3
 * chunks to PCM (24 kHz) as they arrive so the AudioTrack player
 * starts on the first chunk; batch ([synthesizeSpeech]) collects the
 * MP3 whole for the MediaPlayer seam. [modelId] is ignored: the relay
 * fixes the upstream model server-side. Every failure before or
 * mid-stream surfaces as the typed [InferenceException] cause
 * (streaming: [TtsAudioChunk.Error] cause; batch: `Result` failure) —
 * shared billing/session subtypes from `ProvidedInferenceException`,
 * relay-only subtypes from [SpeechRelayException] — so callers keep
 * reacting distinctly, and no path falls back to the metered branch
 * or the deleted function lane. Failures are returned to the caller,
 * never logged here with their throwable; outer handlers record once.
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
                    validateRelayTtsRequest(resolver, provider, credential, text, voice)
                } catch (e: InferenceException) {
                    emit(TtsAudioChunk.Error(e.message ?: "Relay TTS request failed", e))
                    return@flow
                }
            val decoder = decoderFactory()
            try {
                // Abort upstream collection the moment a terminal chunk
                // is emitted (decode failure, relay failure, or Done):
                // a decode Error must not wait for a next relay chunk
                // that may never arrive. The abort unwinds relayFlow
                // (its finally cancels the relay handle); the finally
                // below releases the decoder. Mirrors takeWhile's own
                // AbortFlowException mechanism, caught just below.
                try {
                    relayFlow(text, request).collect { event ->
                        if (!emitStreamEvent(event, decoder)) throw TerminalAbortException()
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
            val request = validateRelayTtsRequest(resolver, provider, credential, text, voice)
            withContext(Dispatchers.IO) { collectBatch(text, request) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Fact-only log (stage/provider, no throwable, no message
            // content): the returned failure itself is recorded once
            // by the outer handler, never logged here.
            logger.debug(TAG, "Relay batch TTS failed provider=$provider")
            Result.failure(e)
        }

    private suspend fun collectBatch(
        text: String,
        request: RelayTtsRequest,
    ): Result<ByteArray> {
        val audio = ByteArrayOutputStream()
        var failure: InferenceException? = null
        relayFlow(text, request).collect { event ->
            when (event) {
                is RelayEvent.Audio -> audio.write(event.mp3Chunk)
                RelayEvent.Done -> Unit
                is RelayEvent.Failed -> failure = event.error
            }
        }
        return failure?.let { Result.failure(it) } ?: Result.success(audio.toByteArray())
    }

    /**
     * Emits the chunks for one relay [event]; returns false at a
     * terminal event (error emitted, or Done emitted after the flush
     * tail) so the caller cancels upstream collection promptly.
     */
    private suspend fun FlowCollector<TtsAudioChunk>.emitStreamEvent(
        event: RelayEvent,
        decoder: Mp3ToPcmDecoder,
    ): Boolean =
        when (event) {
            is RelayEvent.Audio -> emitDecoded(event.mp3Chunk, decoder)
            RelayEvent.Done -> emitFlushed(decoder)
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
                        text = text,
                        voice = request.voice,
                        credentialId = request.credentialId,
                        onAudio = { chunk -> channel.trySend(RelayEvent.Audio(chunk)) },
                        onDone = {
                            channel.trySend(RelayEvent.Done)
                            channel.close()
                        },
                        onError = { error ->
                            channel.trySend(RelayEvent.Failed(error))
                            channel.close()
                        },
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
        data class Audio(val mp3Chunk: ByteArray) : RelayEvent

        data object Done : RelayEvent

        data class Failed(val error: InferenceException) : RelayEvent
    }

    private companion object {
        const val TAG = "RelayTtsService"
    }
}

/** Control-flow abort: unwinds relay collection after a terminal chunk. Never escapes the service. */
private class TerminalAbortException : Exception()

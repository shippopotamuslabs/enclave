package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.application.port.media.TtsMediaStream
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.core.infrastructure.inference.tts.GeminiPcmWav
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.DefaultRelayTtsCredentialResolver
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsCallbacks
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsCredentialResolver
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsHandle
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsInput
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsProtocol
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsSessionRequest
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.TtsAudioFormat
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.validateRelayTtsRequest
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Speech-relay TTS media-stream adapter for Media3 playback.
 *
 * Awaits the relay `ready` frame to allocate only the transport required for
 * the session's wire encoding (`audio/mpeg` piped incrementally for MP3;
 * bounded `audio/wav` wrapped with a RIFF header for 24 kHz PCM16).
 */
internal class RelayMediaStreamService(
    private val provider: ApiProvider,
    private val credential: TtsCredential,
    private val client: RelayTtsClient,
    private val logger: LocalLoggingPort,
    private val resolver: RelayTtsCredentialResolver = DefaultRelayTtsCredentialResolver,
) : TtsMediaStreamServicePort {
    override suspend fun openStream(
        text: String,
        voice: String,
        modelId: String?,
    ): TtsMediaStream =
        withContext(Dispatchers.IO) {
            logger.debug(TAG, "Starting relay TTS media stream")
            val request =
                validateRelayTtsRequest(
                    resolver,
                    RelayTtsInput(provider, credential, text, voice, modelId),
                )
            val state = RelayMediaSessionState(logger)
            val handle =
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
                            onReady = { format -> state.onReady(format) },
                            onAudio = { chunk -> state.onAudio(chunk) },
                            onDone = { state.onDone() },
                            onError = { error -> state.onError(error) },
                        ),
                )
            state.toMediaStream(handle)
        }

    private class RelayMediaSessionState(
        private val logger: LocalLoggingPort,
    ) {
        private val formatRef = AtomicReference<TtsAudioFormat?>(null)
        private val readyFormat = CompletableDeferred<TtsAudioFormat>()
        private val pcmDone = CompletableDeferred<Unit>()
        private val streamError = AtomicReference<Throwable?>(null)
        private var pcmBuffer: ByteArrayOutputStream? = null
        private var pipedOut: PipedOutputStream? = null
        private var pipedIn: PipedInputStream? = null

        fun onReady(format: TtsAudioFormat) {
            if (!formatRef.compareAndSet(null, format)) {
                onError(SpeechRelayException.ProtocolFailure("duplicate_ready"))
                return
            }
            if (format == TtsAudioFormat.PCM16_24K) {
                pcmBuffer = ByteArrayOutputStream()
            } else {
                val out = PipedOutputStream()
                pipedOut = out
                pipedIn = PipedInputStream(out, PIPE_BUFFER_SIZE)
            }
            readyFormat.complete(format)
        }

        fun onAudio(chunk: ByteArray) {
            val format = formatRef.get()
            if (format == null) {
                onError(SpeechRelayException.ProtocolFailure("audio_before_ready"))
                return
            }
            if (format == TtsAudioFormat.PCM16_24K) {
                val buffer = pcmBuffer ?: return
                synchronized(buffer) {
                    if (buffer.size() + chunk.size > RelayTtsProtocol.MAX_AUDIO_BYTES) {
                        onError(SpeechRelayException.ProtocolFailure("audio_too_large"))
                        return
                    }
                    buffer.write(chunk)
                }
                return
            }
            val out = pipedOut ?: return
            try {
                out.write(chunk)
                out.flush()
            } catch (e: IOException) {
                logger.debug(TAG, "Relay media pipe closed by reader: ${e.message}")
            }
        }

        fun onDone() {
            logger.debug(TAG, "Relay TTS stream complete")
            val format = formatRef.get()
            if (format == null) {
                onError(SpeechRelayException.ProtocolFailure("done_before_ready"))
                return
            }
            if (format == TtsAudioFormat.PCM16_24K) {
                pcmDone.complete(Unit)
            }
            closeQuietly(pipedOut)
        }

        fun onError(error: Throwable) {
            streamError.compareAndSet(null, error)
            readyFormat.completeExceptionally(error)
            pcmDone.completeExceptionally(error)
            closeQuietly(pipedOut)
        }

        suspend fun toMediaStream(handle: RelayTtsHandle): TtsMediaStream {
            val format = awaitOrCancel(readyFormat, handle) { closeAll() }
            if (format != TtsAudioFormat.PCM16_24K) {
                val input = pipedIn ?: error("MP3 pipe not initialized")
                return TtsMediaStream(
                    mimeType = MIME_TYPE_MP3,
                    length = null,
                    stream = CancellingErrorAwareInputStream(input, streamError, handle),
                )
            }
            awaitOrCancel(pcmDone, handle) { closeAll() }
            val buffer = pcmBuffer ?: error("PCM buffer not initialized")
            val wavBytes = GeminiPcmWav.wrapPcmInWav(synchronized(buffer) { buffer.toByteArray() })
            return TtsMediaStream(
                mimeType = MIME_TYPE_WAV,
                length = wavBytes.size.toLong(),
                stream = ByteArrayInputStream(wavBytes),
            )
        }

        private suspend fun <T> awaitOrCancel(
            deferred: CompletableDeferred<T>,
            handle: RelayTtsHandle,
            onAbort: () -> Unit,
        ): T {
            var completed = false
            return try {
                deferred.await().also { completed = true }
            } finally {
                if (!completed) {
                    onAbort()
                    handle.cancel()
                }
            }
        }

        private fun closeAll() {
            closeQuietly(pipedOut)
            closeQuietly(pipedIn)
        }

        private fun closeQuietly(closeable: Closeable?) {
            if (closeable == null) return
            try {
                closeable.close()
            } catch (e: IOException) {
                logger.debug(TAG, "Relay media close ignored: ${e.message}")
            }
        }
    }

    private class CancellingErrorAwareInputStream(
        delegate: InputStream,
        private val streamError: AtomicReference<Throwable?>,
        private val handle: RelayTtsHandle,
    ) : FilterInputStream(delegate) {
        override fun read(): Int {
            val result = super.read()
            throwIfStreamFailed(result)
            return result
        }

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            val result = super.read(buffer, offset, length)
            throwIfStreamFailed(result)
            return result
        }

        override fun close() {
            try {
                super.close()
            } finally {
                handle.cancel()
            }
        }

        private fun throwIfStreamFailed(result: Int) {
            val cause = streamError.get()
            if (result == -1 && cause != null) {
                throw IOException("Relay TTS stream failed: ${cause.message}", cause)
            }
        }
    }

    private companion object {
        const val TAG = "RelayMediaStream"
        const val MIME_TYPE_MP3 = "audio/mpeg"
        const val MIME_TYPE_WAV = "audio/wav"
        const val PIPE_BUFFER_SIZE = 64 * 1024
    }
}

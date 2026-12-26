package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.application.port.media.TtsMediaStream
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.core.infrastructure.inference.tts.GeminiPcmWav
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.DefaultRelayTtsCredentialResolver
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsCredentialResolver
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsHandle
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsInput
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.TtsAudioFormat
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.validateRelayTtsRequest
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Speech-relay TTS media-stream adapter for Media3 playback.
 *
 * Awaits the relay `ready` frame to select MIME type from the stream
 * format (`audio/mpeg` piped incrementally for MP3; `audio/wav` wrapped
 * with a RIFF header for 24 kHz PCM16).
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
            val state = RelayPipeState()
            val handle =
                client.synthesize(
                    text = text,
                    voice = request.voice,
                    credentialId = request.credentialId,
                    model = request.model,
                    onReady = { format ->
                        state.formatRef.set(format)
                        state.readyFormat.complete(format)
                    },
                    onAudio = { chunk -> handleAudioChunk(state, chunk) },
                    onDone = { handleDone(state) },
                    onError = { error -> handleError(state, error) },
                )
            state.toMediaStream(handle)
        }

    private fun handleAudioChunk(
        state: RelayPipeState,
        chunk: ByteArray,
    ) {
        if (state.isPcm()) {
            synchronized(state.pcmBuffer) { state.pcmBuffer.write(chunk) }
            return
        }
        try {
            state.pipedOut.write(chunk)
            state.pipedOut.flush()
        } catch (e: IOException) {
            logger.debug(TAG, "Relay media pipe closed by reader: ${e.message}")
        }
    }

    private fun handleDone(state: RelayPipeState) {
        logger.debug(TAG, "Relay TTS stream complete")
        if (state.isPcm()) {
            state.pcmDone.complete(Unit)
        }
        closePipe(state.pipedOut)
    }

    private fun handleError(
        state: RelayPipeState,
        error: Throwable,
    ) {
        state.streamError.set(error)
        state.readyFormat.completeExceptionally(error)
        state.pcmDone.completeExceptionally(error)
        closePipe(state.pipedOut)
    }

    private suspend fun RelayPipeState.toMediaStream(handle: RelayTtsHandle): TtsMediaStream {
        val format = awaitReadyOrCancel(this, handle)
        if (format != TtsAudioFormat.PCM16_24K) {
            return TtsMediaStream(
                mimeType = MIME_TYPE_MP3,
                length = null,
                stream = CancellingErrorAwareInputStream(pipedIn, streamError, handle),
            )
        }
        closePipe(pipedOut)
        awaitPcmOrCancel(this, handle)
        val wavBytes = GeminiPcmWav.wrapPcmInWav(synchronized(pcmBuffer) { pcmBuffer.toByteArray() })
        return TtsMediaStream(
            mimeType = MIME_TYPE_WAV,
            length = wavBytes.size.toLong(),
            stream = ByteArrayInputStream(wavBytes),
        )
    }

    private suspend fun awaitReadyOrCancel(
        state: RelayPipeState,
        handle: RelayTtsHandle,
    ): TtsAudioFormat =
        try {
            state.readyFormat.await()
        } catch (e: CancellationException) {
            closePipe(state.pipedOut)
            handle.cancel()
            throw e
        } catch (e: Exception) {
            closePipe(state.pipedOut)
            handle.cancel()
            throw e
        }

    private suspend fun awaitPcmOrCancel(
        state: RelayPipeState,
        handle: RelayTtsHandle,
    ) {
        try {
            state.pcmDone.await()
        } catch (e: CancellationException) {
            handle.cancel()
            throw e
        } catch (e: Exception) {
            handle.cancel()
            throw e
        }
    }

    private fun closePipe(outputStream: PipedOutputStream) {
        try {
            outputStream.close()
        } catch (e: IOException) {
            logger.debug(TAG, "Relay media pipe close ignored: ${e.message}")
        }
    }

    private class RelayPipeState {
        val formatRef = AtomicReference<TtsAudioFormat?>(null)
        val readyFormat = CompletableDeferred<TtsAudioFormat>()
        val pcmDone = CompletableDeferred<Unit>()
        val pcmBuffer = ByteArrayOutputStream()
        val pipedOut = PipedOutputStream()
        val pipedIn = PipedInputStream(pipedOut, PIPE_BUFFER_SIZE)
        val streamError = AtomicReference<Throwable?>(null)

        fun isPcm(): Boolean = formatRef.get() == TtsAudioFormat.PCM16_24K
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

package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.application.port.media.TtsMediaStream
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.DefaultRelayTtsCredentialResolver
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsCredentialResolver
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsHandle
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.validateRelayTtsRequest
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.error.InferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Speech-relay TTS media-stream adapter (ENC-1167): the Media3 seam
 * twin of the relay streaming service. The relay's binary MP3 chunks
 * are piped into a [PipedOutputStream] backing a [PipedInputStream]
 * that ExoPlayer reads incrementally (MP3 decoded natively by Media3,
 * exactly like the former direct-xAI media adapter).
 *
 * Credential, voice, and text are validated before any stream exists,
 * so those failures throw the typed [InferenceException]
 * from [openStream]; relay gate/socket failures after the session
 * opens surface as an [IOException] whose cause is the typed failure
 * once the pipe drains. Closing the returned stream cancels the
 * relay session (cancel frame + close).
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
            logger.debug(TAG, "Starting MP3 stream for relay TTS")
            val request = validateRelayTtsRequest(resolver, provider, credential, text, voice)
            val pipedOut = PipedOutputStream()
            val pipedIn = PipedInputStream(pipedOut, PIPE_BUFFER_SIZE)
            val streamError = AtomicReference<Throwable?>(null)
            val handle =
                client.synthesize(
                    text = text,
                    voice = request.voice,
                    credentialId = request.credentialId,
                    onAudio = { mp3Chunk ->
                        try {
                            pipedOut.write(mp3Chunk)
                            pipedOut.flush()
                        } catch (e: IOException) {
                            // Reader closed the stream (stop): the pipe is gone.
                            logger.debug(TAG, "Relay media pipe closed by reader: ${e.message}")
                        }
                    },
                    onDone = {
                        logger.debug(TAG, "Relay MP3 stream complete")
                        closePipe(pipedOut)
                    },
                    onError = { error ->
                        streamError.set(error)
                        closePipe(pipedOut)
                    },
                )
            TtsMediaStream(
                mimeType = MIME_TYPE_MP3,
                length = null,
                stream = CancellingErrorAwareInputStream(pipedIn, streamError, handle),
            )
        }

    private fun closePipe(outputStream: PipedOutputStream) {
        runCatching { outputStream.close() }
    }

    /** Pipe reader that cancels the relay session on close and surfaces typed failures. */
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
        const val PIPE_BUFFER_SIZE = 64 * 1024
    }
}

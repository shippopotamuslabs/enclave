package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.application.port.media.TtsMediaStream
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.core.infrastructure.inference.tts.ProvidedTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.SpeechFormat
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Response
import java.io.FilterInputStream
import java.io.InputStream
import javax.inject.Inject

/**
 * Provided TTS media-stream adapter (ENC-1158): the Media3 seam twin
 * of `OpenAiMediaStreamService`. Opens the `providedTts` speech call
 * for MP3 and hands ExoPlayer the live response body, so playback
 * starts on the first bytes instead of waiting for the full audio.
 * Pre-first-byte failures throw the typed
 * [com.browntowndev.enclave.domain.model.error.ProvidedInferenceException]
 * from `openStream` before any stream exists (401/402/403/429/502/503
 * stay distinct in the caller's error path). Closing the returned
 * stream also closes the HTTP response, releasing the connection:
 * the DataSource owns the stream lifecycle, so the response must not
 * be closed eagerly here.
 */
class ProvidedMediaStreamService
    @Inject
    constructor(
        private val client: ProvidedTtsClient,
        private val logger: LocalLoggingPort,
    ) : TtsMediaStreamServicePort {
        override suspend fun openStream(
            text: String,
            voice: String,
            modelId: String?,
        ): TtsMediaStream =
            withContext(Dispatchers.IO) {
                logger.debug(TAG, "Starting MP3 stream for Provided TTS")
                val response = client.openSpeech(text, voice, modelId, SpeechFormat.MP3)
                val body =
                    response.body
                        ?: run {
                            response.close()
                            throw IllegalStateException("Provided TTS response body is null")
                        }
                TtsMediaStream(
                    mimeType = MIME_TYPE_MP3,
                    length = body.contentLength().takeIf { it > 0 },
                    stream = ResponseClosingInputStream(body.byteStream(), response),
                )
            }

        /** Closing the stream closes the owning [Response]. */
        private class ResponseClosingInputStream(
            delegate: InputStream,
            private val response: Response,
        ) : FilterInputStream(delegate) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    response.close()
                }
            }
        }

        /** Exposed for testing to verify MIME type without making HTTP calls. */
        fun expectedMimeType(): String = MIME_TYPE_MP3

        private companion object {
            const val TAG = "ProvidedMediaStream"
            const val MIME_TYPE_MP3 = "audio/mpeg"
        }
    }

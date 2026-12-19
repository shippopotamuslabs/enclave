package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.core.infrastructure.inference.tts.GoogleTtsService
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.application.port.media.TtsMediaStream
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import javax.inject.Inject

/**
 * Google TTS media stream adapter that delegates to the batch synthesizeSpeech API
 * and returns WAV bytes as a [ByteArrayInputStream].
 *
 * Google's Gemini TTS SDK returns generated audio only after generateContent completes,
 * so streaming is not possible. This adapter wraps the WAV bytes in an InputStream
 * so ExoPlayer can play it through the same Media3 notification path.
 */
class GoogleMediaStreamService
    @Inject
    constructor(
        private val modelsApiProvider: () -> com.google.genai.Models,
        private val logger: LocalLoggingPort,
    ) : TtsMediaStreamServicePort {
        private val googleTtsService = GoogleTtsService(modelsApiProvider)

        override suspend fun openStream(
            text: String,
            voice: String,
            modelId: String?,
        ): TtsMediaStream =
            withContext(Dispatchers.IO) {
                val result = googleTtsService.synthesizeSpeech(text, voice, modelId)
                val wavBytes = result.getOrThrow()

                logger.debug(TAG, "Google TTS produced ${wavBytes.size} bytes of WAV audio")

                TtsMediaStream(
                    mimeType = MIME_TYPE_WAV,
                    length = wavBytes.size.toLong(),
                    stream = ByteArrayInputStream(wavBytes),
                )
            }

        /** Exposed for testing to verify MIME type without making API calls. */
        fun expectedMimeType(): String = MIME_TYPE_WAV

        /** Google uses batch mode (not streaming) for audio. */
        fun streamingMode(): String = BATCH_MODE

        companion object {
            private const val TAG = "GoogleMediaStream"
            private const val MIME_TYPE_WAV = "audio/wav"
            private const val BATCH_MODE = "batch"
        }
    }

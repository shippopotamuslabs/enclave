package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.application.port.inference.StreamingTtsServicePort
import com.browntowndev.enclave.application.port.inference.TtsServicePort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.TtsAudioChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okio.Buffer
import javax.inject.Inject

/**
 * Provided TTS service (ENC-1158): the [ApiProvider.PROVIDED][com.browntowndev.enclave.domain.model.inference.ApiProvider.PROVIDED]
 * implementation behind both TTS ports.
 *
 * Streaming ([synthesizeSpeechStreaming]) reads the upstream PCM body
 * incrementally and emits each chunk as it arrives — no full-buffer
 * wait — and cancelling collection closes the response, which cancels
 * the in-flight call. Batch ([synthesizeSpeech]) collects the MP3 body
 * whole for the batch player seam. Pre-first-byte failures surface as
 * [TtsAudioChunk.Error] carrying the typed
 * [com.browntowndev.enclave.domain.model.error.ProvidedInferenceException]
 * cause, so callers map 401/402/403/429/502/503 distinctly; the use
 * cases keep local/BYOK read-aloud untouched on those paths. The
 * [apiKey] factory parameter is ignored: Provided authenticates with
 * the signed-in ID token via [ProvidedTtsClient].
 */
class ProvidedTtsService
    @Inject
    constructor(
        private val client: ProvidedTtsClient,
        private val logger: LoggingPort,
    ) : StreamingTtsServicePort, TtsServicePort {
        override fun synthesizeSpeechStreaming(
            text: String,
            voice: String,
            modelId: String?,
        ): Flow<TtsAudioChunk> =
            // flowOn (not withContext inside the builder): emissions must
            // stay in the collector's context while the blocking reads
            // run on IO.
            flow {
                try {
                    client.openSpeech(text, voice, modelId, FORMAT_PCM).use { response ->
                        val body =
                            response.body
                                ?: throw IllegalStateException("Provided TTS response body is null")
                        val source = body.source()
                        val buffer = Buffer()
                        while (true) {
                            val read = source.read(buffer, CHUNK_BYTES)
                            if (read == -1L) break
                            emit(TtsAudioChunk.Data(buffer.snapshot().toByteArray()))
                            buffer.clear()
                        }
                        emit(TtsAudioChunk.Done)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error(TAG, "Provided streaming TTS failed", e)
                    emit(TtsAudioChunk.Error("Provided TTS request failed: ${e.message}", e))
                }
            }.flowOn(Dispatchers.IO)

        override suspend fun synthesizeSpeech(
            text: String,
            voice: String,
            modelId: String?,
        ): Result<ByteArray> =
            try {
                withContext(Dispatchers.IO) {
                    client.openSpeech(text, voice, modelId, FORMAT_MP3).use { response ->
                        val body =
                            response.body
                                ?: throw IllegalStateException("Provided TTS response body is null")
                        Result.success(body.bytes())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error(TAG, "Provided TTS failed", e)
                Result.failure(e)
            }

        private companion object {
            const val TAG = "ProvidedTtsService"
            const val FORMAT_PCM = "pcm"
            const val FORMAT_MP3 = "mp3"
            const val CHUNK_BYTES = 8192L
        }
    }

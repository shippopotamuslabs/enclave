package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.domain.model.inference.TtsAudioChunk
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.StreamingTtsServicePort
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import javax.inject.Inject

/**
 * xAI streaming TTS service implementation using WebSocket for low-latency audio streaming.
 *
 * Connects to `wss://api.x.ai/v1/tts` and streams audio chunks as they are generated,
 * enabling playback to begin before the full audio is complete.
 *
 * Protocol:
 * - WebSocket URL: wss://api.x.ai/v1/tts?voice={voice}&codec=pcm&sample_rate=24000
 * - Client sends: `{"type": "text.delta", "delta": "..."}` followed by `{"type": "text.done"}`
 * - Server sends: `{"type": "audio.delta", "delta": "<base64-audio>"}` and `{"type": "audio.done"}`
 */
class XAiStreamingTtsService
    @Inject
    constructor(
        private val httpClient: OkHttpClient,
        private val apiKey: String,
        private val logger: LoggingPort,
    ) : StreamingTtsServicePort {
        override fun synthesizeSpeechStreaming(
            text: String,
            voice: String,
            modelId: String?,
        ): Flow<TtsAudioChunk> =
            callbackFlow {
                // Build WebSocket URL with configuration parameters
                // Use PCM format for lowest latency (no decoder overhead)
                val webSocketUrl = XAiTtsWebSocket.buildUrl(voice = voice, codec = XAiTtsCodec.Pcm)
                val request = XAiTtsWebSocket.buildRequest(webSocketUrl, apiKey)

                // Create WebSocket with extended timeouts for TTS generation
                val webSocketClient = XAiTtsWebSocket.webSocketClient(httpClient)

                val webSocket =
                    webSocketClient.newWebSocket(
                        request,
                        XAiTtsWebSocket.createListener(
                            tag = TAG,
                            logger = logger,
                            onOpen = { socket ->
                                logger.debug(TAG, "WebSocket opened for streaming TTS")

                                // Send the text in chunks to the server
                                // For simplicity, send the entire text as one delta
                                // In the future, could chunk by sentences for even lower latency
                                XAiTtsWebSocket.sendText(socket, text)
                            },
                            onAudioBytes = { audioBytes ->
                                if (!isClosedForSend) {
                                    trySend(TtsAudioChunk.Data(audioBytes))
                                }
                            },
                            onDone = { message ->
                                logger.debug(TAG, "Audio streaming complete, trace_id: ${message.trace_id}")
                                if (!isClosedForSend) {
                                    trySend(TtsAudioChunk.Done)
                                    close()
                                }
                            },
                            onError = { message ->
                                logger.error(TAG, "Server error: ${message.message}")
                                if (!isClosedForSend) {
                                    trySend(TtsAudioChunk.Error(message.message ?: "Unknown server error"))
                                    close()
                                }
                            },
                            onParseError = { e ->
                                if (!isClosedForSend) {
                                    trySend(TtsAudioChunk.Error("Failed to parse server message: ${e.message}"))
                                    close()
                                }
                            },
                            onUnknownMessage = { message ->
                                logger.debug(TAG, "Unknown message type: ${message.type}")
                            },
                            onClosing = { code, reason ->
                                logger.debug(TAG, "WebSocket closing: $code - $reason")
                            },
                            onClosed = { code, reason ->
                                logger.debug(TAG, "WebSocket closed: $code - $reason")
                                if (!isClosedForSend) {
                                    trySend(TtsAudioChunk.Done)
                                    close()
                                }
                            },
                            onFailure = { t, response ->
                                val responseInfo =
                                    response?.let { r ->
                                        val code = r.code
                                        val body = r.body?.string()?.take(MAX_ERROR_BODY_LENGTH)
                                        " (HTTP $code${body?.let { ", body: $it" } ?: ""})"
                                    } ?: ""
                                logger.error(TAG, "WebSocket failure$responseInfo", t)
                                if (!isClosedForSend) {
                                    trySend(TtsAudioChunk.Error("WebSocket connection failed$responseInfo: ${t.message}", t))
                                    close(t)
                                }
                            },
                        ),
                    )

                // Handle cancellation
                awaitClose {
                    logger.debug(TAG, "Flow cancelled, closing WebSocket")
                    webSocket.close(1000, "Client closed connection")
                }
            }

        private companion object {
            const val TAG = "XAiStreamingTtsService"
            const val MAX_ERROR_BODY_LENGTH = 200
        }
    }

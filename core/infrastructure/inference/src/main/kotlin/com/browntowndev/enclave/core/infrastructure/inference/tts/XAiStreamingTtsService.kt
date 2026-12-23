package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.domain.model.inference.TtsAudioChunk
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.StreamingTtsServicePort
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Response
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
                                emitAudioChunk(scope = this, audioBytes = audioBytes)
                            },
                            onDone = { message ->
                                logger.debug(TAG, "Audio streaming complete, trace_id: ${message.trace_id}")
                                completeWithDone(scope = this)
                            },
                            onError = { message ->
                                logger.error(TAG, "Server error: ${message.message}")
                                failWithError(
                                    scope = this,
                                    message = message.message ?: "Unknown server error",
                                )
                            },
                            onParseError = { e ->
                                failWithError(
                                    scope = this,
                                    message = "Failed to parse server message: ${e.message}",
                                )
                            },
                            onUnknownMessage = { message ->
                                logger.debug(TAG, "Unknown message type: ${message.type}")
                            },
                            onClosing = { code, reason ->
                                logger.debug(TAG, "WebSocket closing: $code - $reason")
                            },
                            onClosed = { code, reason ->
                                logger.debug(TAG, "WebSocket closed: $code - $reason")
                                completeWithDone(scope = this)
                            },
                            onFailure = { throwable, response ->
                                onWebSocketFailure(
                                    scope = this,
                                    throwable = throwable,
                                    response = response,
                                )
                            },
                        ),
                    )

                // Handle cancellation
                awaitClose {
                    logger.debug(TAG, "Flow cancelled, closing WebSocket")
                    webSocket.close(1000, "Client closed connection")
                }
            }

        private fun emitAudioChunk(
            scope: ProducerScope<TtsAudioChunk>,
            audioBytes: ByteArray,
        ) {
            if (!scope.isClosedForSend) {
                scope.trySend(TtsAudioChunk.Data(audioBytes))
            }
        }

        private fun completeWithDone(scope: ProducerScope<TtsAudioChunk>) {
            if (!scope.isClosedForSend) {
                scope.trySend(TtsAudioChunk.Done)
                scope.close()
            }
        }

        private fun failWithError(
            scope: ProducerScope<TtsAudioChunk>,
            message: String,
            cause: Throwable? = null,
        ) {
            if (!scope.isClosedForSend) {
                val chunk =
                    if (cause != null) {
                        TtsAudioChunk.Error(message, cause)
                    } else {
                        TtsAudioChunk.Error(message)
                    }
                scope.trySend(chunk)
                scope.close(cause)
            }
        }

        private fun onWebSocketFailure(
            scope: ProducerScope<TtsAudioChunk>,
            throwable: Throwable,
            response: Response?,
        ) {
            val responseInfo = describeFailureResponse(response)
            logger.error(TAG, "WebSocket failure$responseInfo", throwable)
            failWithError(
                scope = scope,
                message = "WebSocket connection failed$responseInfo: ${throwable.message}",
                cause = throwable,
            )
        }

        private fun describeFailureResponse(response: Response?): String =
            response?.let { r ->
                val code = r.code
                val body = r.body?.string()?.take(MAX_ERROR_BODY_LENGTH)
                " (HTTP $code${body?.let { ", body: $it" } ?: ""})"
            } ?: ""

        private companion object {
            const val TAG = "XAiStreamingTtsService"
            const val MAX_ERROR_BODY_LENGTH = 200
        }
    }

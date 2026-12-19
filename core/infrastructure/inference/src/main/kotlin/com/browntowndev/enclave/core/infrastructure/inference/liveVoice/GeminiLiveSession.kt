package com.browntowndev.enclave.core.infrastructure.inference.liveVoice

import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.core.infrastructure.inference.OutboundUrlSecurity
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.WebSocket
import java.util.Base64

class GeminiLiveSession(
    private val asset: LiveVoiceProviderAsset,
    private val apiKey: String,
    @get:VisibleForTesting
    internal val tools: List<ToolDefinition> = emptyList(),
) : WebSocketLiveVoiceSession() {
    override fun buildRequest(): Request =
        Request
            .Builder()
            .url(buildGeminiLiveWebSocketUrl())
            .header("x-goog-api-key", apiKey)
            .build()

    override fun parseEvents(text: String): List<LiveVoiceEvent> = parseGeminiLiveEvents(text)

    override fun onSocketOpen(socket: WebSocket) {
        sendSetupMessage(socket)
    }

    override suspend fun sendAudio(pcm16: ByteArray) {
        val payload =
            buildJsonObject {
                put(
                    "realtimeInput",
                    buildJsonObject {
                        put(
                            "mediaChunks",
                            kotlinx.serialization.json.JsonArray(
                                listOf(
                                    buildJsonObject {
                                        put("mimeType", "audio/pcm;rate=16000")
                                        put("data", Base64.getEncoder().encodeToString(pcm16))
                                    },
                                ),
                            ),
                        )
                    },
                )
            }
        sendText(payload.toString())
    }

    override suspend fun commitTurn() {
        // Gemini Live uses continuous streaming; no explicit commit required.
    }

    override suspend fun cancelAssistantResponse() {
        // Gemini Live relies on new user audio to take the floor; no explicit cancel event.
    }

    override suspend fun sendToolResult(
        callId: String,
        name: String,
        resultJson: String,
    ) {
        val socket = currentSocket() ?: return
        socket.send(buildGeminiToolResponseMessage(callId, name, resultJson))
    }

    @VisibleForTesting
    internal fun buildGeminiLiveWebSocketUrl(): String {
        val rawBaseUrl = asset.baseUrl ?: ApiProvider.GOOGLE.defaultBaseUrl() ?: DEFAULT_GOOGLE_BASE_URL
        val wsBase = OutboundUrlSecurity.toWebSocketUrl(rawBaseUrl, "Gemini Live base URL")
        val model = asset.modelName ?: DEFAULT_GEMINI_MODEL
        return "$wsBase/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?model=$model"
    }

    private fun sendSetupMessage(webSocket: WebSocket) {
        webSocket.send(
            buildGeminiLiveSetupPayload(asset.modelName ?: DEFAULT_GEMINI_MODEL, asset.voiceName, tools).toString(),
        )
    }

    private companion object {
        const val DEFAULT_GOOGLE_BASE_URL = "https://generativelanguage.googleapis.com"
        const val DEFAULT_GEMINI_MODEL = "gemini-2.0-flash-live-001"
    }
}

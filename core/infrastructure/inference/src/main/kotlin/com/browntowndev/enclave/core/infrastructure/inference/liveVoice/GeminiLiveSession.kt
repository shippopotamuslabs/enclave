package com.browntowndev.enclave.core.infrastructure.inference.liveVoice

import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.LiveVoiceProviderPolicy
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import java.util.Base64

class GeminiLiveSession(
    asset: LiveVoiceProviderAsset,
    apiKey: String,
    tools: List<ToolDefinition> = emptyList(),
) : WebSocketLiveVoiceSession(asset, apiKey, tools) {
    override fun buildRequest(): Request =
        Request
            .Builder()
            .url(buildGeminiLiveWebSocketUrl())
            .header("x-goog-api-key", apiKey)
            .build()

    override fun parseEvents(text: String): List<LiveVoiceEvent> = parseGeminiLiveEvents(text)

    override fun onSocketOpen() {
        sendSetupMessage()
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
        sendText(buildGeminiToolResponseMessage(callId, name, resultJson))
    }

    @VisibleForTesting
    internal fun buildGeminiLiveWebSocketUrl(): String {
        val wsBase =
            resolveWebSocketBaseUrl(
                "Gemini Live base URL",
                ApiProvider.GOOGLE.defaultBaseUrl() ?: DEFAULT_GOOGLE_BASE_URL,
            )
        val model = resolveModelName(LiveVoiceProviderPolicy.defaultModelId(ApiProvider.GOOGLE).orEmpty())
        return "$wsBase/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?model=$model"
    }

    private fun sendSetupMessage() {
        val model =
            resolveModelName(
                LiveVoiceProviderPolicy.defaultModelId(ApiProvider.GOOGLE).orEmpty(),
            )
        sendText(buildGeminiLiveSetupPayload(model, asset.voiceName, tools).toString())
    }

    private companion object {
        const val DEFAULT_GOOGLE_BASE_URL = "https://generativelanguage.googleapis.com"
    }
}

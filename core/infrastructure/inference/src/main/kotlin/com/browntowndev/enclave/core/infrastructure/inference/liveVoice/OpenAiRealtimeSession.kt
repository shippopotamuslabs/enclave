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
import okhttp3.WebSocket
import java.util.Base64

class OpenAiRealtimeSession(
    asset: LiveVoiceProviderAsset,
    apiKey: String,
    tools: List<ToolDefinition> = emptyList(),
) : WebSocketLiveVoiceSession(asset, apiKey, tools) {
    override fun buildRequest(): Request {
        val requestBuilder =
            Request
                .Builder()
                .url(buildRealtimeWebSocketUrl())
                .header("Authorization", "Bearer $apiKey")
        if (asset.provider == ApiProvider.OPENAI) {
            requestBuilder.header("OpenAI-Beta", "realtime=v1")
        }
        return requestBuilder.build()
    }

    override fun parseEvents(text: String): List<LiveVoiceEvent> = parseOpenAiRealtimeEvents(text)

    override fun onSocketOpen() {
        sendSessionUpdate()
    }

    override suspend fun sendAudio(pcm16: ByteArray) {
        val payload =
            buildJsonObject {
                put("type", "input_audio_buffer.append")
                put("audio", Base64.getEncoder().encodeToString(pcm16))
            }
        sendText(payload.toString())
    }

    override suspend fun commitTurn() {
        sendText("""{"type":"input_audio_buffer.commit"}""")
    }

    override suspend fun cancelAssistantResponse() {
        sendText("""{"type":"response.cancel"}""")
    }

    override suspend fun sendToolResult(
        callId: String,
        name: String,
        resultJson: String,
    ) {
        sendTexts(buildOpenAiToolResultMessages(callId, name, resultJson))
    }

    @VisibleForTesting
    internal fun sendSessionUpdateForTest(socket: WebSocket) {
        attachWebSocketForTest(socket)
        sendSessionUpdate()
    }

    @VisibleForTesting
    internal fun buildRealtimeWebSocketUrl(): String {
        val wsBase =
            resolveWebSocketBaseUrl(
                "Realtime voice base URL",
                asset.provider.defaultBaseUrl() ?: DEFAULT_OPENAI_BASE_URL,
            )
        val model =
            resolveModelName(
                when (asset.provider) {
                    ApiProvider.XAI ->
                        LiveVoiceProviderPolicy.defaultModelId(ApiProvider.XAI).orEmpty()
                    else ->
                        LiveVoiceProviderPolicy.defaultModelId(ApiProvider.OPENAI).orEmpty()
                },
            )
        return "$wsBase/realtime?model=$model"
    }

    private fun sendSessionUpdate() {
        val payload =
            buildJsonObject {
                put("type", "session.update")
                put(
                    "session",
                    buildJsonObject {
                        put(
                            "modalities",
                            kotlinx.serialization.json.JsonArray(
                                listOf(
                                    kotlinx.serialization.json.JsonPrimitive("audio"),
                                    kotlinx.serialization.json.JsonPrimitive("text"),
                                ),
                            ),
                        )
                        put("voice", asset.voiceName)
                        put("input_audio_format", "pcm16")
                        put("output_audio_format", "pcm16")
                        // Without this the server never emits
                        // conversation.item.input_audio_transcription.* events, so the user-side
                        // caption stays empty. whisper-1 is the OpenAI-compatible transcription model.
                        put(
                            "input_audio_transcription",
                            buildJsonObject {
                                put("model", "whisper-1")
                            },
                        )
                        val vadConfig = OpenAiRealtimeSessionVadConfig.forProvider(asset.provider)
                        put(
                            "turn_detection",
                            buildJsonObject {
                                put("type", "server_vad")
                                put("threshold", vadConfig.threshold)
                                put("prefix_padding_ms", vadConfig.prefixPaddingMs)
                                put("silence_duration_ms", vadConfig.silenceDurationMs)
                                put("interrupt_response", true)
                            },
                        )
                        applyOpenAiRealtimeToolsToSession(this, tools)
                    },
                )
            }
        sendText(payload.toString())
    }

    private companion object {
        const val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
    }
}

/** Test-visible server VAD tuning for OpenAI-compatible realtime sessions. */
internal data class OpenAiRealtimeSessionVadSettings(
    val threshold: Double,
    val prefixPaddingMs: Int,
    val silenceDurationMs: Int,
)

internal object OpenAiRealtimeSessionVadConfig {
    fun forProvider(provider: ApiProvider): OpenAiRealtimeSessionVadSettings =
        when (provider) {
            ApiProvider.XAI ->
                OpenAiRealtimeSessionVadSettings(
                    threshold = 0.85,
                    prefixPaddingMs = 333,
                    silenceDurationMs = 900,
                )
            else ->
                OpenAiRealtimeSessionVadSettings(
                    // Lower threshold improves quiet-speech pickup; AEC handles echo.
                    threshold = 0.35,
                    prefixPaddingMs = 400,
                    // Longer silence window so pauses mid-utterance do not commit the turn early.
                    silenceDurationMs = 900,
                )
        }
}

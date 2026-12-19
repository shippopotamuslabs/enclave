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

class OpenAiRealtimeSession(
    private val asset: LiveVoiceProviderAsset,
    private val apiKey: String,
    @get:VisibleForTesting
    internal val tools: List<ToolDefinition> = emptyList(),
) : WebSocketLiveVoiceSession() {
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

    override fun onSocketOpen(socket: WebSocket) {
        sendSessionUpdate(socket)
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
        val socket = currentSocket() ?: return
        buildOpenAiToolResultMessages(callId, name, resultJson).forEach { message ->
            socket.send(message)
        }
    }

    @VisibleForTesting
    internal fun sendSessionUpdateForTest(socket: WebSocket) {
        sendSessionUpdate(socket)
    }

    @VisibleForTesting
    internal fun buildRealtimeWebSocketUrl(): String {
        val rawBaseUrl = asset.baseUrl ?: asset.provider.defaultBaseUrl() ?: DEFAULT_OPENAI_BASE_URL
        val wsBase = OutboundUrlSecurity.toWebSocketUrl(rawBaseUrl, "Realtime voice base URL")
        val model =
            asset.modelName ?: when (asset.provider) {
                ApiProvider.XAI -> DEFAULT_XAI_MODEL
                else -> DEFAULT_OPENAI_MODEL
            }
        return "$wsBase/realtime?model=$model"
    }

    private fun sendSessionUpdate(webSocket: WebSocket) {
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
        webSocket.send(payload.toString())
    }

    private companion object {
        const val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_OPENAI_MODEL = "gpt-4o-realtime-preview"
        const val DEFAULT_XAI_MODEL = "grok-voice-think-fast-1.0"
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

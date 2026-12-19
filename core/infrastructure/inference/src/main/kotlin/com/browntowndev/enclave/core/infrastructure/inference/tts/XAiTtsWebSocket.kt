package com.browntowndev.enclave.core.infrastructure.inference.tts

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Client-to-server message for the xAI WebSocket TTS protocol (ENC-792: shared copy). */
@Serializable
internal data class XAiTtsClientMessage(
    val type: String,
    val delta: String? = null,
)

/** Server-to-client message for the xAI WebSocket TTS protocol (ENC-792: shared copy). */
@Serializable
internal data class XAiTtsServerMessage(
    val type: String,
    val delta: String? = null,
    val message: String? = null,
    val trace_id: String? = null,
)

/**
 * Shared xAI WebSocket TTS framing (ENC-792): URL, Authorization request,
 * client timeouts, Json config, and the text.delta / text.done sequence.
 * Call sites differ only in codec parameters, kept explicit here:
 * streaming is codec=pcm with no bit_rate; media is codec=mp3, bit_rate=128000.
 * Audio-delta handling stays in each service (Flow chunks vs piped stream).
 */
internal object XAiTtsWebSocket {
    val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun buildUrl(
        voice: String,
        codec: String,
        bitRate: Int? = null,
    ): String =
        buildString {
            append("wss://api.x.ai/v1/tts")
            append("?language=auto")
            append("&voice=")
            append(URLEncoder.encode(voice, "UTF-8"))
            append("&codec=")
            append(codec)
            append("&sample_rate=24000")
            if (bitRate != null) {
                append("&bit_rate=")
                append(bitRate)
            }
            append("&optimize_streaming_latency=1")
        }

    fun buildRequest(
        webSocketUrl: String,
        apiKey: String,
    ): Request =
        Request
            .Builder()
            .url(webSocketUrl)
            .header("Authorization", "Bearer $apiKey")
            .build()

    fun webSocketClient(httpClient: OkHttpClient): OkHttpClient =
        httpClient
            .newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .build()

    fun textDeltaMessage(text: String): String =
        json.encodeToString(
            XAiTtsClientMessage.serializer(),
            XAiTtsClientMessage(type = "text.delta", delta = text),
        )

    fun textDoneMessage(): String =
        json.encodeToString(
            XAiTtsClientMessage.serializer(),
            XAiTtsClientMessage(type = "text.done"),
        )

    fun sendText(
        webSocket: WebSocket,
        text: String,
    ) {
        webSocket.send(textDeltaMessage(text))
        webSocket.send(textDoneMessage())
    }

    fun decodeServerMessage(text: String): XAiTtsServerMessage =
        json.decodeFromString(XAiTtsServerMessage.serializer(), text)
}

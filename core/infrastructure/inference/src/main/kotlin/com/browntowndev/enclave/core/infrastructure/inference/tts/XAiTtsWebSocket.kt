package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.core.logging.LocalLoggingPort
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.Base64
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
 * Typed xAI TTS codec variants (ENC-792): the only valid protocol shapes.
 * Streaming is PCM with no bit rate; media is MP3 with a bit rate. Invalid
 * combinations (PCM with a bit rate, MP3 without one) are unrepresentable.
 */
internal sealed interface XAiTtsCodec {
    val codecName: String
    val bitRate: Int?

    data object Pcm : XAiTtsCodec {
        override val codecName: String = "pcm"
        override val bitRate: Int? = null
    }

    data class Mp3(
        override val bitRate: Int = 128_000,
    ) : XAiTtsCodec {
        override val codecName: String = "mp3"
    }
}

/**
 * Shared xAI WebSocket TTS framing (ENC-792): URL, Authorization request,
 * client timeouts, Json config, the text.delta / text.done sequence, and
 * the server-message listener skeleton. Call sites differ only in the
 * typed codec variant and in their audio sink / error propagation, which
 * they supply to [createListener] as callbacks.
 */
internal object XAiTtsWebSocket {
    val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun buildUrl(
        voice: String,
        codec: XAiTtsCodec,
    ): String =
        buildString {
            append("wss://api.x.ai/v1/tts")
            append("?language=auto")
            append("&voice=")
            append(URLEncoder.encode(voice, "UTF-8"))
            append("&codec=")
            append(codec.codecName)
            append("&sample_rate=24000")
            codec.bitRate?.let { bitRate ->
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

    /**
     * Shared server-message listener skeleton: decodes each server message,
     * dispatches on its type, base64-decodes audio deltas (a failed decode
     * is logged and dropped), and closes the socket on onClosing. Services
     * supply only their sink-specific callbacks: [onAudioBytes] receives the
     * decoded bytes, [onDone] / [onError] handle completion and server
     * errors, and [onParseError] handles an undecodable server message.
     * [onOpen], [onUnknownMessage], [onClosing], [onClosed], and [onFailure]
     * keep each service's existing logging and lifecycle behavior.
     */
    fun createListener(
        tag: String,
        logger: LocalLoggingPort,
        onAudioBytes: (ByteArray) -> Unit,
        onDone: (XAiTtsServerMessage) -> Unit,
        onError: (XAiTtsServerMessage) -> Unit,
        onParseError: (Exception) -> Unit,
        onOpen: (WebSocket) -> Unit = {},
        onUnknownMessage: (XAiTtsServerMessage) -> Unit = {},
        onClosing: (Int, String) -> Unit = { _, _ -> },
        onClosed: (Int, String) -> Unit = { _, _ -> },
        onFailure: (Throwable, Response?) -> Unit = { _, _ -> },
    ): WebSocketListener =
        object : WebSocketListener() {
            override fun onOpen(
                webSocket: WebSocket,
                response: Response,
            ) {
                onOpen(webSocket)
            }

            override fun onMessage(
                webSocket: WebSocket,
                text: String,
            ) {
                handleServerMessage(
                    text = text,
                    tag = tag,
                    logger = logger,
                    onAudioBytes = onAudioBytes,
                    onDone = onDone,
                    onError = onError,
                    onParseError = onParseError,
                    onUnknownMessage = onUnknownMessage,
                )
            }

            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String,
            ) {
                onClosing(code, reason)
                webSocket.close(code, reason)
            }

            override fun onClosed(
                webSocket: WebSocket,
                code: Int,
                reason: String,
            ) {
                onClosed(code, reason)
            }

            override fun onFailure(
                webSocket: WebSocket,
                t: Throwable,
                response: Response?,
            ) {
                onFailure(t, response)
            }
        }

    private fun handleServerMessage(
        text: String,
        tag: String,
        logger: LocalLoggingPort,
        onAudioBytes: (ByteArray) -> Unit,
        onDone: (XAiTtsServerMessage) -> Unit,
        onError: (XAiTtsServerMessage) -> Unit,
        onParseError: (Exception) -> Unit,
        onUnknownMessage: (XAiTtsServerMessage) -> Unit,
    ) {
        try {
            val message = decodeServerMessage(text)
            when (message.type) {
                "audio.delta" -> {
                    message.delta?.let { delta ->
                        decodeAudioDelta(delta = delta, tag = tag, logger = logger, onAudioBytes = onAudioBytes)
                    }
                }

                "audio.done" -> onDone(message)

                "error" -> onError(message)

                else -> onUnknownMessage(message)
            }
        } catch (e: Exception) {
            logger.error(tag, "Failed to parse server message", e)
            onParseError(e)
        }
    }

    private fun decodeAudioDelta(
        delta: String,
        tag: String,
        logger: LocalLoggingPort,
        onAudioBytes: (ByteArray) -> Unit,
    ) {
        try {
            onAudioBytes(Base64.getDecoder().decode(delta))
        } catch (e: IllegalArgumentException) {
            logger.error(tag, "Failed to decode base64 audio", e)
        }
    }
}

package com.browntowndev.enclave.core.infrastructure.inference.liveVoice

import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.application.port.media.LiveVoiceSessionPort
import com.browntowndev.enclave.core.infrastructure.inference.OutboundUrlSecurity
import com.browntowndev.enclave.core.infrastructure.inference.withRedirectsDisabled
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * The WebSocket session scaffolding shared by the Live Voice provider
 * sessions (ENC-792): the shared session configuration, the no-read-timeout
 * HTTP client, the socket holder, the events() listener wiring (Error on
 * failure, Closed on close), and the close/awaitClose teardown. Providers
 * supply only their request, their on-open setup message, and their event
 * parsing via the three hooks; every protocol-specific message stays in
 * the provider session. The socket lifecycle has exactly one owner (this
 * class) and one sending surface (sendText/sendTexts).
 */
abstract class WebSocketLiveVoiceSession(
    protected val asset: LiveVoiceProviderAsset,
    protected val apiKey: String,
    @get:VisibleForTesting
    internal val tools: List<ToolDefinition> = emptyList(),
) : LiveVoiceSessionPort {
    private val httpClient =
        OkHttpClient
            .Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
            .withRedirectsDisabled()

    @Volatile
    private var webSocket: WebSocket? = null

    protected abstract fun buildRequest(): Request

    protected abstract fun parseEvents(text: String): List<LiveVoiceEvent>

    protected abstract fun onSocketOpen()

    protected fun sendText(text: String) {
        webSocket?.send(text)
    }

    protected fun sendTexts(texts: Iterable<String>) {
        texts.forEach { sendText(it) }
    }

    protected fun resolveWebSocketBaseUrl(
        label: String,
        fallbackBaseUrl: String,
    ): String = OutboundUrlSecurity.toWebSocketUrl(asset.baseUrl ?: fallbackBaseUrl, label)

    protected fun resolveModelName(defaultModel: String): String = asset.modelName ?: defaultModel

    final override fun events(): Flow<LiveVoiceEvent> =
        callbackFlow {
            val listener =
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        this@WebSocketLiveVoiceSession.webSocket = webSocket
                        onSocketOpen()
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        parseEvents(text).forEach { trySend(it) }
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        trySend(LiveVoiceEvent.Error(t.message ?: "WebSocket connection failed"))
                        close()
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        trySend(LiveVoiceEvent.Closed)
                        close()
                    }
                }

            webSocket = httpClient.newWebSocket(buildRequest(), listener)

            awaitClose {
                teardownSocket("session closed")
            }
        }

    override suspend fun close() {
        teardownSocket("client closed")
    }

    private fun teardownSocket(reason: String) {
        webSocket?.close(1000, reason)
        webSocket = null
        shutdownHttpClient()
    }

    @VisibleForTesting
    internal fun attachWebSocketForTest(socket: WebSocket) {
        webSocket = socket
    }

    @VisibleForTesting
    internal fun httpClientForTest(): OkHttpClient = httpClient

    private fun shutdownHttpClient() {
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
    }
}

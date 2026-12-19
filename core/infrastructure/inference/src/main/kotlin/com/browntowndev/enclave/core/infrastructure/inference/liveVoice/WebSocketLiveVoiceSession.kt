package com.browntowndev.enclave.core.infrastructure.inference.liveVoice

import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.application.port.media.LiveVoiceSession
import com.browntowndev.enclave.core.infrastructure.inference.withRedirectsDisabled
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
 * sessions (ENC-792): the no-read-timeout HTTP client, the socket holder,
 * the events() listener wiring (Error on failure, Closed on close), and
 * the close/awaitClose teardown. Providers supply only their request,
 * their on-open setup message, and their event parsing via the three
 * hooks; every protocol-specific message stays in the provider session.
 */
abstract class WebSocketLiveVoiceSession : LiveVoiceSession {
    private val httpClient =
        OkHttpClient
            .Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
            .withRedirectsDisabled()

    @Volatile
    protected var webSocket: WebSocket? = null

    protected abstract fun buildRequest(): Request

    protected abstract fun parseEvents(text: String): List<LiveVoiceEvent>

    protected abstract fun onSocketOpen(socket: WebSocket)

    protected fun currentSocket(): WebSocket? = webSocket

    protected fun sendText(text: String) {
        webSocket?.send(text)
    }

    final override fun events(): Flow<LiveVoiceEvent> =
        callbackFlow {
            val listener =
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        onSocketOpen(webSocket)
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
                webSocket?.close(1000, "session closed")
                webSocket = null
                shutdownHttpClient()
            }
        }

    override suspend fun close() {
        webSocket?.close(1000, "client closed")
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

package com.browntowndev.enclave.core.infrastructure.inference.tts

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared tuned WebSocket client builder for the speech-relay clients
 * (ENC-1166 STT, ENC-1167 TTS): the relaxed read/write timeouts and
 * ping interval both relay sessions need. The direct-to-xAI TTS
 * framing (URL, delta messages, listener skeleton) was deleted with
 * the direct synthesis entry points (ENC-1167); the relay STT client
 * (`RelaySttClientImpl`, ENC-1166) retains this builder, building its
 * per-session client through it, while the TTS relay factory builds
 * one tuned client once through it.
 */
internal object XAiTtsWebSocket {
    fun webSocketClient(httpClient: OkHttpClient): OkHttpClient =
        httpClient
            .newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .build()
}

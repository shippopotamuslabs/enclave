package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.infrastructure.inference.tts.XAiTtsWebSocket
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.error.InferenceException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Socket creation seam so unit tests drive the listener with a stub socket. */
fun interface RelaySocketFactory {
    fun connect(
        request: Request,
        listener: WebSocketListener,
    ): WebSocket
}

internal class OkHttpRelaySocketFactory(
    baseClient: OkHttpClient,
) : RelaySocketFactory {
    private val tunedClient: OkHttpClient = XAiTtsWebSocket.webSocketClient(baseClient)

    override fun connect(
        request: Request,
        listener: WebSocketListener,
    ): WebSocket = tunedClient.newWebSocket(request, listener)
}

/** Live relay session handle; [cancel] sends the relay cancel frame and closes. */
class RelayTtsHandle(
    private val webSocket: WebSocket,
) {
    fun cancel() {
        webSocket.send(RelayTtsProtocol.cancelFrameJson())
        webSocket.close(RelayTtsProtocol.NORMAL_CLOSE_CODE, "client cancelled")
    }
}

/** Module-internal callbacks for one relay TTS session. */
internal class RelayTtsCallbacks(
    val onReady: (TtsAudioFormat) -> Unit = {},
    val onAudio: (ByteArray) -> Unit,
    val onDone: () -> Unit,
    val onError: (InferenceException) -> Unit,
)

/** Module-internal session parameters sent in the relay `start`/`text` frames. */
internal data class RelayTtsSessionRequest(
    val text: String,
    val voice: String?,
    val credentialId: String?,
    val model: String? = null,
)

internal fun mapRelayPreSocketFailure(throwable: Throwable): InferenceException =
    when (throwable) {
        is ProvidedInferenceException -> throwable
        is SpeechRelayException -> throwable
        else ->
            if (isFirebaseAuthFailure(throwable)) {
                ProvidedInferenceException.Unauthenticated(throwable)
            } else {
                SpeechRelayException.NetworkUnavailable(throwable)
            }
    }

private fun isFirebaseAuthFailure(throwable: Throwable): Boolean =
    generateSequence(throwable) { it.cause }
        .any { it.javaClass.name == FIREBASE_AUTH_EXCEPTION_CLASS }

private const val FIREBASE_AUTH_EXCEPTION_CLASS = "com.google.firebase.auth.FirebaseAuthException"

/**
 * Streaming TTS client for the speech relay. Opens one WebSocket session per
 * utterance, authenticates in-band with the Firebase ID token, and enforces
 * `ready` -> binary audio -> `done` frame ordering.
 */
@Singleton
class RelayTtsClient
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        httpClient: OkHttpClient,
        private val logger: LoggingPort,
    ) {
        private var socketFactory: RelaySocketFactory = OkHttpRelaySocketFactory(httpClient)

        constructor(
            tokenPort: ProvidedInferenceTokenPort,
            logger: LoggingPort,
            socketFactory: RelaySocketFactory,
        ) : this(
            tokenPort = tokenPort,
            httpClient = OkHttpClient(),
            logger = logger,
        ) {
            this.socketFactory = socketFactory
        }

        private class RelayListenerState(
            val idToken: String,
            val sessionRequest: RelayTtsSessionRequest,
            val callbacks: RelayTtsCallbacks,
            val terminated: AtomicBoolean = AtomicBoolean(false),
            val readyReceived: AtomicBoolean = AtomicBoolean(false),
        ) {
            fun fail(
                webSocket: WebSocket,
                error: InferenceException,
            ) {
                if (terminated.compareAndSet(false, true)) {
                    callbacks.onError(error)
                    webSocket.close(RelayTtsProtocol.NORMAL_CLOSE_CODE, "protocol error")
                }
            }

            fun succeed() {
                if (terminated.compareAndSet(false, true)) {
                    callbacks.onDone()
                }
            }
        }

        internal suspend fun synthesize(
            sessionRequest: RelayTtsSessionRequest,
            callbacks: RelayTtsCallbacks,
        ): RelayTtsHandle {
            val idToken =
                fetchIdToken()?.takeIf { it.isNotBlank() }
                    ?: throw ProvidedInferenceException.Unauthenticated()
            val listener =
                createListener(
                    RelayListenerState(
                        idToken = idToken,
                        sessionRequest = sessionRequest,
                        callbacks = callbacks,
                    ),
                )
            val request = Request.Builder().url(RelayTtsProtocol.SPEECH_RELAY_URL).build()
            val webSocket = connectSocket(request, listener)
            return RelayTtsHandle(webSocket)
        }

        private fun createListener(state: RelayListenerState): WebSocketListener =
            object : WebSocketListener() {
                override fun onOpen(
                    webSocket: WebSocket,
                    response: Response,
                ) {
                    webSocket.send(
                        RelayTtsProtocol.startFrameJson(
                            idToken = state.idToken,
                            credentialId = state.sessionRequest.credentialId,
                            voice = state.sessionRequest.voice,
                            model = state.sessionRequest.model,
                        ),
                    )
                }

                override fun onMessage(
                    webSocket: WebSocket,
                    text: String,
                ) {
                    handleTextFrame(webSocket, text, state)
                }

                override fun onMessage(
                    webSocket: WebSocket,
                    bytes: ByteString,
                ) {
                    if (state.terminated.get()) return
                    if (!state.readyReceived.get()) {
                        state.fail(webSocket, SpeechRelayException.ProtocolFailure("audio_before_ready"))
                        return
                    }
                    state.callbacks.onAudio(bytes.toByteArray())
                }

                override fun onClosing(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String,
                ) {
                    webSocket.close(code, reason)
                }

                override fun onClosed(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String,
                ) {
                    if (state.terminated.compareAndSet(false, true)) {
                        state.callbacks.onError(
                            SpeechRelayException.NetworkUnavailable(IOException("Relay closed before done: $code")),
                        )
                    }
                }

                override fun onFailure(
                    webSocket: WebSocket,
                    t: Throwable,
                    response: Response?,
                ) {
                    if (state.terminated.compareAndSet(false, true)) {
                        state.callbacks.onError(SpeechRelayException.NetworkUnavailable(t))
                    }
                }
            }

        private fun handleTextFrame(
            webSocket: WebSocket,
            frameText: String,
            state: RelayListenerState,
        ) {
            when (val frame = RelayTtsProtocol.parseServerFrame(frameText)) {
                is RelayServerFrame.Ready -> {
                    if (!state.readyReceived.compareAndSet(false, true)) {
                        state.fail(webSocket, SpeechRelayException.ProtocolFailure("duplicate_ready"))
                        return
                    }
                    state.callbacks.onReady(frame.format)
                    webSocket.send(RelayTtsProtocol.textFrameJson(text = state.sessionRequest.text))
                }
                RelayServerFrame.Done -> {
                    if (!state.readyReceived.get()) {
                        state.fail(webSocket, SpeechRelayException.ProtocolFailure("done_before_ready"))
                        return
                    }
                    state.succeed()
                    webSocket.close(RelayTtsProtocol.NORMAL_CLOSE_CODE, "done")
                }
                is RelayServerFrame.Error -> {
                    logger.warning(TAG, "Relay TTS error reason=${frame.reason}")
                    state.fail(webSocket, RelayTtsProtocol.mapErrorReason(frame.reason))
                }
                RelayServerFrame.Unknown -> logger.debug(TAG, "Ignoring unknown relay frame")
                RelayServerFrame.Malformed -> state.fail(webSocket, SpeechRelayException.ProtocolFailure("malformed_frame"))
            }
        }

        @Suppress("TooGenericExceptionCaught")
        private suspend fun fetchIdToken(): String? =
            try {
                tokenPort.idToken()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw mapRelayPreSocketFailure(e)
            }

        @Suppress("TooGenericExceptionCaught")
        private fun connectSocket(
            request: Request,
            listener: WebSocketListener,
        ): WebSocket =
            try {
                socketFactory.connect(request, listener)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw mapRelayPreSocketFailure(e)
            }

        private companion object {
            const val TAG = "RelayTtsClient"
        }
    }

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

/**
 * Production factory over the relaxed relay WebSocket client: the
 * tuned client is built once from the injected base client through
 * the shared [XAiTtsWebSocket] builder and reused for every session.
 */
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

/**
 * Maps a pre-socket failure (ID-token fetch or socket connect) onto
 * the typed relay failure contract (ENC-1167): already-typed failures
 * pass through, Firebase auth failures become
 * [ProvidedInferenceException.Unauthenticated], and everything else
 * (IO, connect) becomes the transient, retryable
 * [SpeechRelayException.NetworkUnavailable] with the cause preserved.
 * The inference module carries no firebase-auth dependency, and
 * `Tasks.await()` surfaces auth failure wrapped as an
 * `ExecutionException` cause (or thrown directly), so auth failures
 * are classified by class name along the cause chain.
 */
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
 * Streaming TTS client for the speech relay (ENC-1167): opens one
 * WebSocket session per utterance to `wss://.../v1/speech/realtime`,
 * authenticates in-band with the signed-in ID token in the `start`
 * frame (no key material ever travels client-side), then streams
 * binary MP3 chunks as the upstream produces them.
 *
 * Exactly one of [onDone]/[onError] fires per session; [onAudio] fires
 * per binary frame until then. Cancellation is explicit via
 * [RelayTtsHandle.cancel] (cancel frame + close), matching the relay's
 * discard semantics. Text, tokens, and audio are never logged.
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

        /** Test-friendly constructor: fake token port + stub socket factory. */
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

        /**
         * Opens a relay session and streams one utterance. Throws a
         * typed [InferenceException] before any socket opens when the
         * ID token cannot be fetched (signed out / auth failure ->
         * [ProvidedInferenceException.Unauthenticated]) or the connect
         * itself fails ([SpeechRelayException.NetworkUnavailable]);
         * every later failure arrives via [onError] as a typed
         * [InferenceException]. No raw exception escapes this call.
         */
        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        suspend fun synthesize(
            text: String,
            voice: String?,
            credentialId: String?,
            model: String? = null,
            onReady: (TtsAudioFormat) -> Unit = {},
            onAudio: (ByteArray) -> Unit,
            onDone: () -> Unit,
            onError: (InferenceException) -> Unit,
        ): RelayTtsHandle {
            val idToken =
                fetchIdToken()?.takeIf { it.isNotBlank() }
                    ?: throw ProvidedInferenceException.Unauthenticated()
            val terminated = AtomicBoolean(false)
            fun fail(error: InferenceException) {
                if (terminated.compareAndSet(false, true)) {
                    onError(error)
                }
            }
            fun succeed() {
                if (terminated.compareAndSet(false, true)) {
                    onDone()
                }
            }
            val utteranceText = text
            val listener =
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        webSocket.send(
                            RelayTtsProtocol.startFrameJson(
                                idToken = idToken,
                                credentialId = credentialId,
                                voice = voice,
                                model = model,
                            ),
                        )
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        frameText: String,
                    ) {
                        when (val frame = RelayTtsProtocol.parseServerFrame(frameText)) {
                            is RelayServerFrame.Ready -> {
                                onReady(frame.format)
                                webSocket.send(RelayTtsProtocol.textFrameJson(text = utteranceText))
                            }
                            RelayServerFrame.Done -> {
                                succeed()
                                webSocket.close(RelayTtsProtocol.NORMAL_CLOSE_CODE, "done")
                            }

                            is RelayServerFrame.Error -> {
                                logger.warning(TAG, "Relay TTS error reason=${frame.reason}")
                                fail(RelayTtsProtocol.mapErrorReason(frame.reason))
                            }

                            RelayServerFrame.Unknown -> logger.debug(TAG, "Ignoring unknown relay frame")
                            RelayServerFrame.Malformed -> fail(SpeechRelayException.ProtocolFailure("malformed_frame"))
                        }
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        bytes: ByteString,
                    ) {
                        if (!terminated.get()) {
                            onAudio(bytes.toByteArray())
                        }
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
                        fail(SpeechRelayException.NetworkUnavailable(IOException("Relay closed before done: $code")))
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        fail(SpeechRelayException.NetworkUnavailable(t))
                    }
                }
            val request = Request.Builder().url(RelayTtsProtocol.SPEECH_RELAY_URL).build()
            val webSocket = connectSocket(request, listener)
            return RelayTtsHandle(webSocket)
        }

        /**
         * Fetches the ID token, typing failures via
         * [mapRelayPreSocketFailure] (auth -> Unauthenticated,
         * IO -> NetworkUnavailable); cancellation propagates unchanged.
         */
        @Suppress("TooGenericExceptionCaught")
        private suspend fun fetchIdToken(): String? =
            try {
                tokenPort.idToken()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw mapRelayPreSocketFailure(e)
            }

        /**
         * Connects the relay socket, typing any connect failure via
         * [mapRelayPreSocketFailure] as NetworkUnavailable.
         */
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

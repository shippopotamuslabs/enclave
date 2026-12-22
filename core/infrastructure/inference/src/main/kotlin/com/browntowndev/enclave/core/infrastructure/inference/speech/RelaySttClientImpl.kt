package com.browntowndev.enclave.core.infrastructure.inference.speech

import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.core.infrastructure.inference.tts.XAiTtsWebSocket
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.sttVaultCredentialId
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import javax.inject.Inject
import javax.inject.Singleton

/** Seam for opening the relay socket; production delegates to OkHttp. */
internal fun interface RelaySocketFactory {
    fun connect(
        client: OkHttpClient,
        request: Request,
        listener: WebSocketListener,
    ): WebSocket
}

/**
 * Streaming STT client for the deployed speech relay (ENC-1166):
 * opens one WebSocket session per [stream] collection, resolves the
 * Firebase ID token fresh for that session (never cached across
 * sessions; signed-out emits `Failed(SIGNED_OUT)` without opening
 * a socket), threads the vault credential id when a vaulted STT
 * credential exists (see `sttVaultCredentialId`; a resolver failure
 * fails closed as `CREDENTIAL_RESOLUTION_FAILED` — never silently
 * metered), queues PCM until the relay's `ready` frame, sends
 * `finish` when the audio flow completes, and sends `cancel` +
 * disconnect when collection is cancelled. Any terminal relay
 * failure surfaces as one [StreamingSttEvent.Failed] carrying the
 * typed [StreamingSttFailure]; partials are never promoted to a
 * final. Tokens, transcripts, and audio are never logged — only
 * failure codes and failure messages.
 *
 * Wire shapes mirror `relay/src/protocol.ts`; session semantics
 * (auth/entitlement/rate-limit/metering gates, error-then-close)
 * mirror `relay/src/session.ts`. Per-session state lives in
 * [RelaySession].
 */
@Singleton
class RelaySttClientImpl
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    internal constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val credentialResolver: suspend () -> String?,
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
        private val endpointUrl: String,
        private val socketFactory: RelaySocketFactory,
        private val producerDispatcher: CoroutineDispatcher,
    ) : StreamingSttPort {
        @Inject
        constructor(
            tokenPort: ProvidedInferenceTokenPort,
            apiModelPort: ApiModelPort,
            loggingPort: LoggingPort,
            okHttpClient: OkHttpClient,
        ) : this(
            tokenPort = tokenPort,
            credentialResolver = { sttVaultCredentialId(apiModelPort.getAllCredentials()) },
            loggingPort = loggingPort,
            okHttpClient = okHttpClient,
            endpointUrl = RelaySttProtocol.RELAY_STT_ENDPOINT_URL,
            socketFactory = RelaySocketFactory { client, request, listener ->
                client.newWebSocket(request, listener)
            },
            producerDispatcher = Dispatchers.IO,
        )

        override fun stream(audio: Flow<FloatArray>): Flow<StreamingSttEvent> =
            callbackFlow {
                val idToken =
                    resolveToken() ?: run {
                        trySend(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT))
                        close()
                        return@callbackFlow
                    }
                val credentialId =
                    when (val resolution = resolveCredentialId()) {
                        is CredentialResolution.Resolved -> resolution.credentialId
                        CredentialResolution.Failed -> {
                            trySend(StreamingSttEvent.Failed(StreamingSttFailure.CREDENTIAL_RESOLUTION_FAILED))
                            close()
                            return@callbackFlow
                        }
                    }
                val session =
                    RelaySession(
                        loggingPort = loggingPort,
                        emit = { trySend(it) },
                        closeFlow = { close() },
                    )
                val startFrame = RelaySttProtocol.encodeStart(idToken, credentialId)
                val connected =
                    socketFactory.connect(
                        XAiTtsWebSocket.webSocketClient(okHttpClient),
                        Request
                            .Builder()
                            .url(endpointUrl)
                            .build(),
                        relayListener(session, startFrame),
                    )
                session.attach(connected)

                launch(producerDispatcher) { pumpAudio(audio, session) }

                awaitClose { session.cancelAndClose() }
            }

        private fun relayListener(
            session: RelaySession,
            startFrame: String,
        ): WebSocketListener =
            object : WebSocketListener() {
                override fun onOpen(
                    webSocket: WebSocket,
                    response: Response,
                ) = session.onOpen(webSocket, startFrame)

                override fun onMessage(
                    webSocket: WebSocket,
                    text: String,
                ) {
                    when (val frame = RelaySttProtocol.parse(text)) {
                        RelayFrame.Ready -> session.onReadyFrame(webSocket)
                        is RelayFrame.Partial -> session.onPartial(frame.text)
                        is RelayFrame.Final -> session.onFinal(frame.text)
                        is RelayFrame.Error -> session.onErrorFrame(frame.failure)
                        RelayFrame.Done, RelayFrame.Unknown -> Unit
                    }
                }

                override fun onFailure(
                    webSocket: WebSocket,
                    t: Throwable,
                    response: Response?,
                ) = session.onFailure(t)

                override fun onClosed(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String,
                ) = session.onClosed()

                override fun onClosing(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String,
                ) {
                    webSocket.close(code, reason)
                }
            }

        private suspend fun pumpAudio(
            audio: Flow<FloatArray>,
            session: RelaySession,
        ) {
            try {
                audio.takeWhile { !session.isSettled }.collect { samples ->
                    session.offerAudio(Pcm16Encoder.encode(samples))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.warning(TAG, "Relay STT audio send failed: ${e.message}")
                session.fail(StreamingSttFailure.UNAVAILABLE)
            }
            session.finish()
        }

        private suspend fun resolveToken(): String? =
            try {
                tokenPort.idToken()?.takeIf { it.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.warning(TAG, "Relay STT token lookup failed: ${e.message}")
                null
            }

        /**
         * Fail-closed credential resolution: null means "no vaulted
         * credential" (Provided branch); a throw is distinguished by
         * the caller via [CREDENTIAL_RESOLUTION_FAILED] so a BYOK
         * user's session never silently burns metered allowance.
         * The sentinel wraps the failure because `null` alone cannot
         * separate the two outcomes.
         */
        private suspend fun resolveCredentialId(): CredentialResolution =
            try {
                CredentialResolution.Resolved(credentialResolver()?.takeIf { it.isNotBlank() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.warning(TAG, "Relay STT credential resolve failed: ${e.message}")
                CredentialResolution.Failed
            }

        private sealed interface CredentialResolution {
            data class Resolved(
                val credentialId: String?,
            ) : CredentialResolution

            data object Failed : CredentialResolution
        }

        private companion object {
            const val TAG = "RelayStt"
        }
    }

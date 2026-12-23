package com.browntowndev.enclave.core.infrastructure.inference.speech

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.infrastructure.inference.RecordingWebSocket
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import kotlin.test.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

/**
 * Relay STT client tests (ENC-1166) over a fake WebSocketListener seam:
 * the factory captures the listener the client registers, and tests
 * drive relay frames (`relay/src/session.ts` shapes) through it while
 * asserting the exact client frames recorded on the fake socket.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RelaySttClientImplTest {
    private class FakeSocketFactory(
        val socket: RecordingWebSocket = RecordingWebSocket(),
    ) : RelaySocketFactory {
        var listener: WebSocketListener? = null
            private set
        var request: Request? = null
            private set
        var connectCalls = 0
            private set

        override fun connect(
            client: OkHttpClient,
            request: Request,
            listener: WebSocketListener,
        ): WebSocket {
            connectCalls++
            this.request = request
            this.listener = listener
            return socket
        }
    }

    private fun createClient(
        factory: FakeSocketFactory,
        producerDispatcher: CoroutineDispatcher,
        token: String? = "tok-1",
        credentialResolver: suspend () -> String? = { null },
    ): RelaySttClientImpl =
        RelaySttClientImpl(
            tokenPort = ProvidedInferenceTokenPort { token },
            credentialResolver = credentialResolver,
            loggingPort = FakeLoggingPort(),
            okHttpClient = OkHttpClient(),
            endpointUrl = "ws://127.0.0.1:9/v1/speech/realtime",
            socketFactory = factory,
            producerDispatcher = producerDispatcher,
        )

    private fun openResponse(): Response =
        Response
            .Builder()
            .request(Request.Builder().url("ws://127.0.0.1:9/v1/speech/realtime").build())
            .protocol(Protocol.HTTP_1_1)
            .code(101)
            .message("Switching Protocols")
            .build()

    private fun JsonObject.primitive(name: String): JsonPrimitive {
        val element = assertNotNull(this[name], "missing field $name")
        return assertNotNull(element as? JsonPrimitive, "field $name is not primitive")
    }

    private fun startJson(factory: FakeSocketFactory): JsonObject {
        val element = Json.parseToJsonElement(factory.socket.sentTexts.first())
        return assertNotNull(element as? JsonObject)
    }

    private fun FakeSocketFactory.listenerOrFail(): WebSocketListener =
        assertNotNull(listener, "client must have connected a socket")

    @Test
    fun happyPath_partialsThenFinal_finishAndPcmFlushedAfterReady() =
        runTest {
            val factory = FakeSocketFactory()
            val client = createClient(factory, UnconfinedTestDispatcher(testScheduler))
            val events =
                async(UnconfinedTestDispatcher(testScheduler)) {
                    client.stream(flowOf(floatArrayOf(0.5f, -0.5f), floatArrayOf(0f))).toList()
                }

            val listener = factory.listenerOrFail()
            listener.onOpen(factory.socket, openResponse())
            val start = startJson(factory)
            assertEquals("start", start.primitive("type").content)
            assertEquals("stt", start.primitive("kind").content)
            assertEquals("tok-1", start.primitive("idToken").content)
            assertFalse(start.containsKey("credentialId"))
            assertFalse(start.containsKey("keywords"))

            listener.onMessage(factory.socket, """{"type":"ready","sessionId":"s-1","kind":"stt"}""")
            // Buffered PCM flushes after ready, then the queued finish frame.
            assertEquals(2, factory.socket.sentByteStrings.size)
            assertTrue(
                factory.socket.sentByteStrings[0].toByteArray().contentEquals(byteArrayOf(-1, 63, 1, -64)),
            )
            assertTrue(factory.socket.sentTexts.contains("""{"type":"finish"}"""))

            // Unknown frames are tolerated mid-session.
            listener.onMessage(factory.socket, """{"type":"futureThing","x":1}""")
            listener.onMessage(factory.socket, """{"type":"partial","text":"hello"}""")
            listener.onMessage(factory.socket, """{"type":"final","text":"hello world"}""")

            assertEquals(
                listOf(
                    StreamingSttEvent.Ready,
                    StreamingSttEvent.Partial("hello"),
                    StreamingSttEvent.Final("hello world"),
                ),
                events.await(),
            )
            assertFalse(factory.socket.sentTexts.contains("""{"type":"cancel"}"""))
            assertTrue(factory.socket.closeCount >= 1)
        }

    @Test
    fun authErrorFrame_failsWithTypedReasonWithoutRetry() =
        runTest {
            val factory = FakeSocketFactory()
            val client = createClient(factory, UnconfinedTestDispatcher(testScheduler))
            val events =
                async(UnconfinedTestDispatcher(testScheduler)) {
                    client.stream(flowOf(floatArrayOf(0f))).toList()
                }

            val listener = factory.listenerOrFail()
            listener.onOpen(factory.socket, openResponse())
            listener.onMessage(factory.socket, """{"type":"error","reason":"unauthenticated"}""")

            assertEquals(
                listOf(StreamingSttEvent.Failed(StreamingSttFailure.UNAUTHENTICATED)),
                events.await(),
            )
            assertEquals(1, factory.connectCalls)
        }

    @Test
    fun socketFailureMidStream_failsAfterPartialsWithoutFinal() =
        runTest {
            val factory = FakeSocketFactory()
            val client = createClient(factory, UnconfinedTestDispatcher(testScheduler))
            val events =
                async(UnconfinedTestDispatcher(testScheduler)) {
                    client.stream(flowOf(floatArrayOf(0f))).toList()
                }

            val listener = factory.listenerOrFail()
            listener.onOpen(factory.socket, openResponse())
            listener.onMessage(factory.socket, """{"type":"ready","sessionId":"s-1","kind":"stt"}""")
            listener.onMessage(factory.socket, """{"type":"partial","text":"hel"}""")
            listener.onFailure(factory.socket, IOException("boom"), null)

            assertEquals(
                listOf(
                    StreamingSttEvent.Ready,
                    StreamingSttEvent.Partial("hel"),
                    StreamingSttEvent.Failed(StreamingSttFailure.NETWORK_ERROR),
                ),
                events.await(),
            )
        }

    @Test
    fun cancellation_sendsCancelFrameAndClosesSocket() =
        runTest {
            val factory = FakeSocketFactory()
            val client = createClient(factory, UnconfinedTestDispatcher(testScheduler))
            val job =
                async(UnconfinedTestDispatcher(testScheduler)) {
                    client.stream(flowOf(floatArrayOf(0.5f))).toList()
                }

            val listener = factory.listenerOrFail()
            listener.onOpen(factory.socket, openResponse())
            listener.onMessage(factory.socket, """{"type":"ready","sessionId":"s-1","kind":"stt"}""")

            job.cancel()
            runCurrent()

            assertTrue(factory.socket.sentTexts.contains("""{"type":"cancel"}"""))
            assertTrue(factory.socket.closeCount >= 1)
            assertTrue(runCatching { job.await() }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        }

    @Test
    fun credentialId_tracksVaultMarkerPresence() =
        runTest {
            val presentFactory = FakeSocketFactory()
            val presentClient =
                createClient(
                    presentFactory,
                    UnconfinedTestDispatcher(testScheduler),
                    credentialResolver = { "cred-1" },
                )
            val presentEvents =
                async(UnconfinedTestDispatcher(testScheduler)) {
                    presentClient.stream(flowOf(floatArrayOf(0f))).toList()
                }
            presentFactory.listenerOrFail().onOpen(presentFactory.socket, openResponse())
            assertEquals("cred-1", startJson(presentFactory).primitive("credentialId").content)
            presentFactory.listenerOrFail().onMessage(
                presentFactory.socket,
                """{"type":"error","reason":"credential_not_found"}""",
            )
            assertEquals(
                listOf(StreamingSttEvent.Failed(StreamingSttFailure.CREDENTIAL_NOT_FOUND)),
                presentEvents.await(),
            )

            val absentFactory = FakeSocketFactory()
            val absentClient = createClient(absentFactory, UnconfinedTestDispatcher(testScheduler))
            absentClient.stream(flowOf(floatArrayOf(0f))).test {
                assertEquals(1, absentFactory.connectCalls)
                absentFactory.listenerOrFail().onOpen(absentFactory.socket, openResponse())
                assertFalse(startJson(absentFactory).containsKey("credentialId"))
                absentFactory.listenerOrFail().onFailure(absentFactory.socket, IOException("boom"), null)
                assertEquals(StreamingSttEvent.Failed(StreamingSttFailure.NETWORK_ERROR), awaitItem())
                awaitComplete()
            }
        }

    @Test
    fun credentialResolverThrows_failsClosedWithoutOpeningSocket() =
        runTest {
            val factory = FakeSocketFactory()
            val client =
                createClient(
                    factory,
                    UnconfinedTestDispatcher(testScheduler),
                    credentialResolver = { throw IOException("vault store unavailable") },
                )

            val events = client.stream(flowOf(floatArrayOf(0f))).toList()

            assertEquals(
                listOf(StreamingSttEvent.Failed(StreamingSttFailure.CREDENTIAL_RESOLUTION_FAILED)),
                events,
            )
            assertEquals(0, factory.connectCalls)
        }

    @Test
    fun signedOut_failsWithoutOpeningSocket() =
        runTest {
            val factory = FakeSocketFactory()
            val client = createClient(factory, StandardTestDispatcher(testScheduler), token = null)

            val events = client.stream(flowOf(floatArrayOf(0f))).toList()

            assertEquals(listOf(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT)), events)
            assertEquals(0, factory.connectCalls)
        }
}

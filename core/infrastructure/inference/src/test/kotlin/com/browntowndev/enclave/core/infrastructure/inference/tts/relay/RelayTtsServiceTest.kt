package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.TtsAudioChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.ExecutionException

/** Stub socket recording every send/`close`; tests drive the listener directly. */
class StubRelaySocket : WebSocket {
    var listener: WebSocketListener? = null
    val sentTexts = mutableListOf<String>()
    var closeCode: Int? = null
    var closeReason: String? = null

    /** Completes when the client sends its text frame (ready consumed). */
    val textFrameSent = CompletableDeferred<Unit>()

    override fun request(): Request =
        Request.Builder().url(RelayTtsProtocol.SPEECH_RELAY_URL).build()

    override fun queueSize(): Long = 0

    override fun send(text: String): Boolean {
        sentTexts += text
        if (text.contains("\"type\":\"text\"")) {
            textFrameSent.complete(Unit)
        }
        return true
    }

    override fun send(bytes: ByteString): Boolean = true

    override fun close(
        code: Int,
        reason: String?,
    ): Boolean {
        closeCode = code
        closeReason = reason
        return true
    }

    override fun cancel() = Unit

    fun open() {
        listener?.onOpen(
            this,
            Response
                .Builder()
                .request(request())
                .protocol(Protocol.HTTP_1_1)
                .code(101)
                .message("Switching Protocols")
                .build(),
        )
    }

    fun receiveText(frameText: String) = listener?.onMessage(this, frameText)

    fun receiveBytes(bytes: ByteArray) = listener?.onMessage(this, bytes.toByteString())

    fun failSocket(cause: Throwable) = listener?.onFailure(this, cause, null)
}

/** Identity MP3-to-PCM fake: chunks pass through, flush returns [flushBytes]. */
class FakeMp3Decoder(
    var flushBytes: ByteArray = ByteArray(0),
    var failOnDecode: Boolean = false,
    var failOnFlush: Boolean = false,
) : Mp3ToPcmDecoder {
    var releaseCount = 0
        private set

    override fun decode(chunk: ByteArray): ByteArray {
        if (failOnDecode) throw IllegalStateException("fake decode failure")
        return chunk
    }

    override fun flush(): ByteArray {
        if (failOnFlush) throw IllegalStateException("fake flush failure")
        return flushBytes
    }

    override fun release() {
        releaseCount++
    }
}

/**
 * Relay TTS service tests (ENC-1167) over the stub-socket seam: the
 * listener is driven frame-by-frame in relay protocol order (start ->
 * ready -> text -> binary MP3 -> done). Socket creation and text-frame
 * delivery are awaited through latches, never sleep-polling.
 */
class RelayTtsServiceTest {
    private val sockets = mutableListOf<StubRelaySocket>()
    private var socketLatch = CompletableDeferred<StubRelaySocket>()

    private val socketFactory =
        RelaySocketFactory { _, listener ->
            StubRelaySocket().also {
                it.listener = listener
                sockets += it
                socketLatch.complete(it)
            }
        }

    private fun serviceWith(
        provider: ApiProvider = ApiProvider.PROVIDED,
        credential: TtsCredential = TtsCredential.Provided,
        tokenPort: ProvidedInferenceTokenPort = FakeProvidedInferenceTokenPort("test-id-token"),
        socketFactoryOverride: RelaySocketFactory = socketFactory,
        resolver: RelayTtsCredentialResolver = DefaultRelayTtsCredentialResolver,
        decoder: FakeMp3Decoder = FakeMp3Decoder(),
    ): RelayTtsService {
        val client =
            RelayTtsClient(
                tokenPort = tokenPort,
                logger = FakeLoggingPort(),
                socketFactory = socketFactoryOverride,
            )
        return RelayTtsService(
            provider = provider,
            credential = credential,
            client = client,
            logger = FakeLoggingPort(),
            resolver = resolver,
            decoderFactory = { decoder },
        )
    }

    private suspend fun awaitSocket(): StubRelaySocket =
        withTimeout(TEST_TIMEOUT_MS) { socketLatch.await() }

    private fun resetSocketLatch() {
        sockets.clear()
        socketLatch = CompletableDeferred()
    }

    private fun StubRelaySocket.startAndReady() {
        open()
        receiveText("""{"type":"ready","sessionId":"s-1","kind":"tts"}""")
    }

    @Test
    fun `streaming emits chunks in order then Done and sends start then text`() =
        runBlocking {
            val service = serviceWith()
            val collecting =
                async(Dispatchers.IO) {
                    service
                        .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                        .toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveBytes(byteArrayOf(1, 2, 3))
            socket.receiveBytes(byteArrayOf(4, 5))
            socket.receiveText("""{"type":"done"}""")

            val chunks = collecting.await()
            assertEquals(TtsAudioChunk.Done, chunks.last())
            val audio = chunks.filterIsInstance<TtsAudioChunk.Data>().flatMap { it.bytes.asList() }
            assertEquals(listOf<Byte>(1, 2, 3, 4, 5), audio)
            assertEquals(
                """{"type":"start","kind":"tts","idToken":"test-id-token","voice":"eve"}""",
                socket.sentTexts[0],
            )
            assertEquals("""{"type":"text","text":"hello"}""", socket.sentTexts[1])
        }

    @Test
    fun `streaming burst beyond the old buffer arrives complete and in order with slow collector`() =
        runBlocking {
            val service = serviceWith()
            val received = mutableListOf<TtsAudioChunk>()
            val collecting =
                async(Dispatchers.IO) {
                    service
                        .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                        .collect { chunk ->
                            received += chunk
                            delay(2)
                        }
                }
            val socket = awaitSocket()
            socket.startAndReady()
            val chunkCount = 100
            repeat(chunkCount) { index -> socket.receiveBytes(byteArrayOf(index.toByte())) }
            socket.receiveText("""{"type":"done"}""")

            withTimeout(TEST_TIMEOUT_MS) { collecting.await() }
            assertEquals(chunkCount + 1, received.size)
            val audio = received.filterIsInstance<TtsAudioChunk.Data>().map { it.bytes.single() }
            assertEquals((0 until chunkCount).map { it.toByte() }, audio)
            assertEquals(TtsAudioChunk.Done, received.last())
        }

    @Test
    fun `streaming flush tail is emitted as a final data chunk`() =
        runBlocking {
            val service = serviceWith(decoder = FakeMp3Decoder(flushBytes = byteArrayOf(9)))
            val collecting =
                async(Dispatchers.IO) {
                    service
                        .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                        .toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveBytes(byteArrayOf(1))
            socket.receiveText("""{"type":"done"}""")

            val chunks = collecting.await()
            val audio = chunks.filterIsInstance<TtsAudioChunk.Data>().flatMap { it.bytes.asList() }
            assertEquals(listOf<Byte>(1, 9), audio)
            assertEquals(TtsAudioChunk.Done, chunks.last())
        }

    @Test
    fun `vaulted xai asset threads credentialId in the start frame`() =
        runBlocking {
            val service =
                serviceWith(
                    provider = ApiProvider.XAI,
                    credential = TtsCredential.Vaulted("cred-9"),
                )
            val collecting =
                async(Dispatchers.IO) {
                    service
                        .synthesizeSpeechStreaming(text = "hello", voice = "ara", modelId = null)
                        .toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveText("""{"type":"done"}""")
            collecting.await()

            assertEquals(
                """{"type":"start","kind":"tts","idToken":"test-id-token","credentialId":"cred-9","voice":"ara"}""",
                socket.sentTexts[0],
            )
        }

    @Test
    fun `blank voice is omitted from the start frame`() =
        runBlocking {
            val service = serviceWith()
            val collecting =
                async(Dispatchers.IO) {
                    service
                        .synthesizeSpeechStreaming(text = "hello", voice = "  ", modelId = null)
                        .toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveText("""{"type":"done"}""")
            collecting.await()

            assertEquals(
                """{"type":"start","kind":"tts","idToken":"test-id-token"}""",
                socket.sentTexts[0],
            )
        }

    @Test
    fun `device-key xai fails closed as VaultCredentialRequired without a socket`() =
        runBlocking {
            val chunks =
                serviceWith(provider = ApiProvider.XAI, credential = TtsCredential.DeviceKey("alias-1"))
                    .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                    .toList()

            assertTrue(sockets.isEmpty())
            val error = chunks.single() as TtsAudioChunk.Error
            assertTrue(error.cause is SpeechRelayException.VaultCredentialRequired, "${error.cause}")
        }

    @Test
    fun `throwing credential resolver fails closed without a socket`() =
        runBlocking {
            val resolver =
                RelayTtsCredentialResolver { _, _ -> throw IllegalStateException("resolver boom") }
            val chunks =
                serviceWith(resolver = resolver)
                    .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                    .toList()

            assertTrue(sockets.isEmpty())
            val error = chunks.single() as TtsAudioChunk.Error
            assertTrue(error.cause is SpeechRelayException.VaultCredentialRequired, "${error.cause}")
        }

    @Test
    fun `voice and model are forwarded to the relay without client-side provider filtering`() =
        runBlocking {
            val service = serviceWith(provider = ApiProvider.OPENAI, credential = TtsCredential.Vaulted("cred-oa"))
            val collecting =
                async(Dispatchers.IO) {
                    service
                        .synthesizeSpeechStreaming(text = "hello", voice = "alloy", modelId = "tts-1")
                        .toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveText("""{"type":"done"}""")
            collecting.await()

            assertEquals(
                """{"type":"start","kind":"tts","idToken":"test-id-token","credentialId":"cred-oa","voice":"alloy","model":"tts-1"}""",
                socket.sentTexts[0],
            )
        }

    @Test
    fun `pcm16_24k streaming bypasses mp3 decoder`() =
        runBlocking {
            val decoder = FakeMp3Decoder(failOnDecode = true, failOnFlush = true)
            val service =
                serviceWith(
                    provider = ApiProvider.GOOGLE,
                    credential = TtsCredential.Vaulted("cred-g"),
                    decoder = decoder,
                )
            val collecting =
                async(Dispatchers.IO) {
                    service
                        .synthesizeSpeechStreaming(text = "hello", voice = "Kore", modelId = "gemini-3.1-flash-tts-preview")
                        .toList()
                }
            val socket = awaitSocket()
            socket.open()
            socket.receiveText("""{"type":"ready","sessionId":"s-1","kind":"tts","format":"pcm16_24k"}""")
            socket.receiveBytes(byteArrayOf(1, 2, 3, 4))
            socket.receiveText("""{"type":"done"}""")

            val chunks = collecting.await()
            assertEquals(2, chunks.size)
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), (chunks[0] as TtsAudioChunk.Data).bytes)
            assertEquals(TtsAudioChunk.Done, chunks[1])
        }

    @Test
    fun `signed out emits Unauthenticated without a socket`() =
        runBlocking {
            val chunks =
                serviceWith(tokenPort = FakeProvidedInferenceTokenPort(null))
                    .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                    .toList()

            assertTrue(sockets.isEmpty())
            val error = chunks.single() as TtsAudioChunk.Error
            assertTrue(error.cause is ProvidedInferenceException.Unauthenticated, "${error.cause}")
        }

    @Test
    fun `io token failure emits typed NetworkUnavailable without a socket`() =
        runBlocking {
            val tokenPort =
                object : ProvidedInferenceTokenPort {
                    override suspend fun idToken(): String? = throw IOException("token fetch boom")
                }
            val chunks =
                serviceWith(tokenPort = tokenPort)
                    .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                    .toList()

            assertTrue(sockets.isEmpty())
            val error = chunks.single() as TtsAudioChunk.Error
            assertTrue(error.cause is SpeechRelayException.NetworkUnavailable, "${error.cause}")
        }

    @Test
    fun `wrapped token failure emits typed NetworkUnavailable without a socket`() =
        runBlocking {
            val tokenPort =
                object : ProvidedInferenceTokenPort {
                    override suspend fun idToken(): String? =
                        throw ExecutionException(IOException("wrapped token boom"))
                }
            val chunks =
                serviceWith(tokenPort = tokenPort)
                    .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                    .toList()

            assertTrue(sockets.isEmpty())
            val error = chunks.single() as TtsAudioChunk.Error
            assertTrue(error.cause is SpeechRelayException.NetworkUnavailable, "${error.cause}")
        }

    @Test
    fun `connect failure emits typed NetworkUnavailable`() =
        runBlocking {
            val failingFactory =
                RelaySocketFactory { _, _ -> throw IOException("connect boom") }
            val chunks =
                serviceWith(socketFactoryOverride = failingFactory)
                    .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                    .toList()

            assertTrue(sockets.isEmpty())
            val error = chunks.single() as TtsAudioChunk.Error
            assertTrue(error.cause is SpeechRelayException.NetworkUnavailable, "${error.cause}")
        }

    @Test
    fun `blank and over-long texts fail as ProtocolFailure without a socket`() =
        runBlocking {
            val blank =
                serviceWith()
                    .synthesizeSpeechStreaming(text = "  ", voice = "eve", modelId = null)
                    .toList()
            val blankError = blank.single() as TtsAudioChunk.Error
            assertEquals(
                "text_blank",
                (blankError.cause as SpeechRelayException.ProtocolFailure).reason,
            )

            val long =
                serviceWith()
                    .synthesizeSpeechStreaming(
                        text = "x".repeat(RelayTtsProtocol.MAX_TTS_TEXT_CHARS + 1),
                        voice = "eve",
                        modelId = null,
                    ).toList()
            val longError = long.single() as TtsAudioChunk.Error
            assertEquals(
                "text_too_long",
                (longError.cause as SpeechRelayException.ProtocolFailure).reason,
            )
            assertTrue(sockets.isEmpty())
        }

    @Test
    fun `relay error frames map to typed streaming failures`() =
        runBlocking {
            val cases =
                listOf(
                    "unauthenticated" to ProvidedInferenceException.Unauthenticated(),
                    "entitlement_required" to ProvidedInferenceException.EntitlementRequired("entitlement_required"),
                    "allowance_exhausted" to ProvidedInferenceException.AllowanceExhausted(),
                    "rate_limited" to ProvidedInferenceException.RateLimited(),
                    "credential_not_found" to SpeechRelayException.CredentialNotFound(),
                    "protocol" to SpeechRelayException.ProtocolFailure("protocol"),
                )
            for ((reason, expected) in cases) {
                resetSocketLatch()
                val collecting =
                    async(Dispatchers.IO) {
                        serviceWith()
                            .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                            .toList()
                    }
                val socket = awaitSocket()
                socket.startAndReady()
                socket.receiveText("""{"type":"error","reason":"$reason"}""")

                val chunks = collecting.await()
                val error = chunks.single() as TtsAudioChunk.Error
                assertEquals(expected::class, error.cause?.let { it::class }, "reason=$reason")
            }
        }

    @Test
    fun `socket failure mid-stream keeps partial audio then emits NetworkUnavailable`() =
        runBlocking {
            val collecting =
                async(Dispatchers.IO) {
                    serviceWith()
                        .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                        .toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveBytes(byteArrayOf(7, 8))
            socket.failSocket(IOException("connection reset"))

            val chunks = collecting.await()
            assertEquals(2, chunks.size)
            assertArrayEquals(byteArrayOf(7, 8), (chunks[0] as TtsAudioChunk.Data).bytes)
            val error = chunks[1] as TtsAudioChunk.Error
            assertTrue(error.cause is SpeechRelayException.NetworkUnavailable, "${error.cause}")
        }

    @Test
    fun `decoder failure mid-stream emits ProtocolFailure and releases`() =
        runBlocking {
            val decoder = FakeMp3Decoder(failOnDecode = true)
            val collecting =
                async(Dispatchers.IO) {
                    serviceWith(decoder = decoder)
                        .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                        .toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveBytes(byteArrayOf(1))

            val chunks = withTimeout(TEST_TIMEOUT_MS) { collecting.await() }
            val error = chunks.single() as TtsAudioChunk.Error
            val cause = error.cause
            assertTrue(cause is SpeechRelayException.ProtocolFailure, "$cause")
            assertEquals("decode_failed", (cause as SpeechRelayException.ProtocolFailure).reason)
            assertEquals(1, decoder.releaseCount)
        }

    @Test
    fun `flush failure emits ProtocolFailure without Done and releases`() =
        runBlocking {
            val decoder = FakeMp3Decoder(failOnFlush = true)
            val collecting =
                async(Dispatchers.IO) {
                    serviceWith(decoder = decoder)
                        .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                        .toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveBytes(byteArrayOf(1))
            socket.receiveText("""{"type":"done"}""")

            val chunks = withTimeout(TEST_TIMEOUT_MS) { collecting.await() }
            assertEquals(2, chunks.size)
            assertArrayEquals(byteArrayOf(1), (chunks[0] as TtsAudioChunk.Data).bytes)
            val error = chunks[1] as TtsAudioChunk.Error
            val cause = error.cause
            assertTrue(cause is SpeechRelayException.ProtocolFailure, "$cause")
            assertEquals("decode_flush_failed", (cause as SpeechRelayException.ProtocolFailure).reason)
            assertEquals(1, decoder.releaseCount)
        }

    @Test
    fun `cancelling collection sends the cancel frame and closes the socket`() =
        runBlocking {
            val collecting =
                async(Dispatchers.IO) {
                    serviceWith()
                        .synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null)
                        .toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            withTimeout(TEST_TIMEOUT_MS) { socket.textFrameSent.await() }
            collecting.cancel()
            try {
                withTimeout(TEST_TIMEOUT_MS) { collecting.await() }
                fail("expected CancellationException")
            } catch (e: CancellationException) {
                // Cancellation reached the flow and unwound it.
            }

            assertTrue(socket.sentTexts.contains("""{"type":"cancel"}"""), "${socket.sentTexts}")
            assertEquals(RelayTtsProtocol.NORMAL_CLOSE_CODE, socket.closeCode)
        }

    @Test
    fun `batch collects the mp3 whole on success`() =
        runBlocking {
            val synthesizing =
                async(Dispatchers.IO) {
                    serviceWith().synthesizeSpeech(text = "hello", voice = "eve", modelId = null)
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveBytes(byteArrayOf(1, 2))
            socket.receiveBytes(byteArrayOf(3))
            socket.receiveText("""{"type":"done"}""")

            val result = synthesizing.await()
            assertTrue(result.isSuccess)
            assertArrayEquals(byteArrayOf(1, 2, 3), result.getOrThrow())
        }

    @Test
    fun `batch failure is a typed Result failure`() =
        runBlocking {
            val synthesizing =
                async(Dispatchers.IO) {
                    serviceWith().synthesizeSpeech(text = "hello", voice = "eve", modelId = null)
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveText("""{"type":"error","reason":"allowance_exhausted"}""")

            val result = synthesizing.await()
            assertTrue(result.isFailure)
            assertTrue(
                result.exceptionOrNull() is ProvidedInferenceException.AllowanceExhausted,
                "${result.exceptionOrNull()}",
            )
        }

    @Test
    fun `batch device-key xai fails closed without a socket`() =
        runBlocking {
            val result =
                serviceWith(provider = ApiProvider.XAI, credential = TtsCredential.DeviceKey("alias-1"))
                    .synthesizeSpeech(text = "hello", voice = "eve", modelId = null)

            assertTrue(sockets.isEmpty())
            assertTrue(result.isFailure)
            assertTrue(
                result.exceptionOrNull() is SpeechRelayException.VaultCredentialRequired,
                "${result.exceptionOrNull()}",
            )
        }

    @Test
    fun `batch pcm16_24k wraps raw pcm in wav header`() =
        runBlocking {
            val synthesizing =
                async(Dispatchers.IO) {
                    serviceWith(provider = ApiProvider.GOOGLE, credential = TtsCredential.Vaulted("cred-g"))
                        .synthesizeSpeech(text = "hello", voice = "Kore", modelId = "gemini-3.1-flash-tts-preview")
                }
            val socket = awaitSocket()
            socket.open()
            socket.receiveText("""{"type":"ready","sessionId":"s-1","kind":"tts","format":"pcm16_24k"}""")
            socket.receiveBytes(byteArrayOf(5, 6, 7, 8))
            socket.receiveText("""{"type":"done"}""")

            val bytes = synthesizing.await().getOrThrow()
            assertEquals(48, bytes.size)
            assertEquals("RIFF", bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII))
            assertArrayEquals(byteArrayOf(5, 6, 7, 8), bytes.copyOfRange(44, 48))
        }

    @Test
    fun `over-limit model id fails pre-socket with model_too_long`() =
        runBlocking {
            val chunks =
                serviceWith(provider = ApiProvider.OPENAI, credential = TtsCredential.Vaulted("cred-oa"))
                    .synthesizeSpeechStreaming(text = "hello", voice = "alloy", modelId = "a".repeat(129))
                    .toList()

            assertTrue(sockets.isEmpty())
            val cause = (chunks.single() as TtsAudioChunk.Error).cause as SpeechRelayException.ProtocolFailure
            assertEquals("model_too_long", cause.reason)
        }

    @Test
    fun `invalid model id fails pre-socket with model_invalid`() =
        runBlocking {
            val chunks =
                serviceWith(provider = ApiProvider.GOOGLE, credential = TtsCredential.Vaulted("cred-g"))
                    .synthesizeSpeechStreaming(text = "hello", voice = "Puck", modelId = "../secret")
                    .toList()

            assertTrue(sockets.isEmpty())
            val cause = (chunks.single() as TtsAudioChunk.Error).cause as SpeechRelayException.ProtocolFailure
            assertEquals("model_invalid", cause.reason)
        }

    @Test
    fun `over-limit voice fails pre-socket with voice_too_long`() =
        runBlocking {
            val chunks =
                serviceWith(provider = ApiProvider.OPENAI, credential = TtsCredential.Vaulted("cred-oa"))
                    .synthesizeSpeechStreaming(text = "hello", voice = "v".repeat(65), modelId = "tts-1")
                    .toList()

            assertTrue(sockets.isEmpty())
            val cause = (chunks.single() as TtsAudioChunk.Error).cause as SpeechRelayException.ProtocolFailure
            assertEquals("voice_too_long", cause.reason)
        }

    @Test
    fun `duplicate ready frame fails with duplicate_ready`() =
        runBlocking {
            val collecting =
                async(Dispatchers.IO) {
                    serviceWith().synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null).toList()
                }
            val socket = awaitSocket()
            socket.startAndReady()
            socket.receiveText("""{"type":"ready","sessionId":"s-1","kind":"tts","format":"pcm16_24k"}""")

            val cause = (collecting.await().single() as TtsAudioChunk.Error).cause as SpeechRelayException.ProtocolFailure
            assertEquals("duplicate_ready", cause.reason)
        }

    @Test
    fun `audio arriving before ready fails with audio_before_ready`() =
        runBlocking {
            val collecting =
                async(Dispatchers.IO) {
                    serviceWith().synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null).toList()
                }
            val socket = awaitSocket()
            socket.open()
            socket.receiveBytes(byteArrayOf(1, 2, 3))

            val cause = (collecting.await().single() as TtsAudioChunk.Error).cause as SpeechRelayException.ProtocolFailure
            assertEquals("audio_before_ready", cause.reason)
        }

    @Test
    fun `done arriving before ready fails with done_before_ready`() =
        runBlocking {
            val collecting =
                async(Dispatchers.IO) {
                    serviceWith().synthesizeSpeechStreaming(text = "hello", voice = "eve", modelId = null).toList()
                }
            val socket = awaitSocket()
            socket.open()
            socket.receiveText("""{"type":"done"}""")

            val cause = (collecting.await().single() as TtsAudioChunk.Error).cause as SpeechRelayException.ProtocolFailure
            assertEquals("done_before_ready", cause.reason)
        }

    private companion object {
        const val TEST_TIMEOUT_MS = 5_000L
    }
}

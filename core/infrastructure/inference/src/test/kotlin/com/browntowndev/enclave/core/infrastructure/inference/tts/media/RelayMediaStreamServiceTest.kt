package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelaySocketFactory
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.StubRelaySocket
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.io.IOException

class RelayMediaStreamServiceTest {
    private var socketLatch = CompletableDeferred<StubRelaySocket>()

    private val socketFactory =
        RelaySocketFactory { _, listener ->
            StubRelaySocket().also {
                it.listener = listener
                socketLatch.complete(it)
            }
        }

    private fun serviceWith(
        provider: ApiProvider = ApiProvider.PROVIDED,
        credential: TtsCredential = TtsCredential.Provided,
    ): RelayMediaStreamService {
        val client =
            RelayTtsClient(
                tokenPort = FakeProvidedInferenceTokenPort(),
                logger = FakeLoggingPort(),
                socketFactory = socketFactory,
            )
        return RelayMediaStreamService(
            provider = provider,
            credential = credential,
            client = client,
            logger = FakeLoggingPort(),
        )
    }

    private suspend fun awaitSocket(): StubRelaySocket = withTimeout(5_000L) { socketLatch.await() }

    private fun StubRelaySocket.startAndReady(format: String = "mp3") {
        open()
        receiveText("""{"type":"ready","sessionId":"s-1","kind":"tts","format":"$format"}""")
    }

    @Test
    fun `openStream pipes mp3 chunks to the reader then ends at done`() =
        runBlocking {
            val opening =
                async(Dispatchers.IO) {
                    serviceWith().openStream(text = "hello", voice = "eve", modelId = null)
                }
            val socket = awaitSocket()
            socket.startAndReady("mp3")
            val stream = opening.await()
            assertEquals("audio/mpeg", stream.mimeType)
            socket.receiveBytes(byteArrayOf(7, 8))
            socket.receiveBytes(byteArrayOf(9))
            socket.receiveText("""{"type":"done"}""")

            stream.stream.use { input ->
                assertArrayEquals(byteArrayOf(7, 8, 9), input.readBytes())
            }
        }

    @Test
    fun `openStream wraps pcm16_24k stream in wav header`() =
        runBlocking {
            val opening =
                async(Dispatchers.IO) {
                    serviceWith(provider = ApiProvider.GOOGLE, credential = TtsCredential.Vaulted("cred-g"))
                        .openStream(text = "hello", voice = "Kore", modelId = "gemini-3.1-flash-tts-preview")
                }
            val socket = awaitSocket()
            socket.startAndReady("pcm16_24k")
            socket.receiveBytes(byteArrayOf(1, 2, 3, 4))
            socket.receiveText("""{"type":"done"}""")

            val stream = opening.await()
            assertEquals("audio/wav", stream.mimeType)
            assertEquals(48L, stream.length)
            val bytes = stream.stream.use { it.readBytes() }
            assertEquals("RIFF", bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII))
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), bytes.copyOfRange(44, 48))
        }

    @Test
    fun `mid-stream relay error surfaces as IOException with the typed cause`() =
        runBlocking {
            val opening =
                async(Dispatchers.IO) {
                    serviceWith().openStream(text = "hello", voice = "eve", modelId = null)
                }
            val socket = awaitSocket()
            socket.startAndReady("mp3")
            val stream = opening.await()
            socket.receiveBytes(byteArrayOf(7))
            socket.receiveText("""{"type":"error","reason":"rate_limited"}""")

            try {
                stream.stream.use { input -> input.readBytes() }
                fail("expected IOException")
            } catch (e: IOException) {
                assertTrue(e.cause is ProvidedInferenceException.RateLimited, "${e.cause}")
            }
        }

    @Test
    fun `device-key credential throws VaultCredentialRequired from openStream without a socket`() =
        runBlocking {
            try {
                serviceWith(provider = ApiProvider.OPENAI, credential = TtsCredential.DeviceKey("alias-1"))
                    .openStream(text = "hello", voice = "alloy", modelId = null)
                fail("expected VaultCredentialRequired")
            } catch (e: SpeechRelayException.VaultCredentialRequired) {
                assertTrue(true)
            }
            assertTrue(!socketLatch.isCompleted)
        }

    @Test
    fun `relay error before ready throws typed failure from openStream`() =
        runBlocking {
            supervisorScope {
                val opening =
                    async(Dispatchers.IO) {
                        serviceWith().openStream(text = "hello", voice = "eve", modelId = null)
                    }
                val socket = awaitSocket()
                socket.open()
                socket.receiveText("""{"type":"error","reason":"credential_not_found"}""")

                try {
                    opening.await()
                    fail("expected CredentialNotFound")
                } catch (e: SpeechRelayException.CredentialNotFound) {
                    assertTrue(true)
                }
            }
        }

    @Test
    fun `relay error mid-pcm throws typed failure from openStream`() =
        runBlocking {
            supervisorScope {
                val opening =
                    async(Dispatchers.IO) {
                        serviceWith(provider = ApiProvider.GOOGLE, credential = TtsCredential.Vaulted("cred-g"))
                            .openStream(text = "hello", voice = "Kore", modelId = "gemini-3.1-flash-tts-preview")
                    }
                val socket = awaitSocket()
                socket.startAndReady("pcm16_24k")
                socket.receiveBytes(byteArrayOf(1, 2))
                socket.receiveText("""{"type":"error","reason":"rate_limited"}""")

                try {
                    opening.await()
                    fail("expected RateLimited")
                } catch (e: ProvidedInferenceException.RateLimited) {
                    assertTrue(true)
                }
            }
        }

    @Test
    fun `done before ready fails openStream with done_before_ready`() =
        runBlocking {
            supervisorScope {
                val opening =
                    async(Dispatchers.IO) {
                        serviceWith().openStream(text = "hello", voice = "eve", modelId = null)
                    }
                val socket = awaitSocket()
                socket.open()
                socket.receiveText("""{"type":"done"}""")

                try {
                    opening.await()
                    fail("expected ProtocolFailure")
                } catch (e: SpeechRelayException.ProtocolFailure) {
                    assertEquals("done_before_ready", e.reason)
                }
            }
        }

    @Test
    fun `closing the stream cancels the relay session`() =
        runBlocking {
            val opening =
                async(Dispatchers.IO) {
                    serviceWith().openStream(text = "hello", voice = "eve", modelId = null)
                }
            val socket = awaitSocket()
            socket.startAndReady("mp3")
            val stream = opening.await()

            stream.stream.close()

            assertTrue(socket.sentTexts.contains("""{"type":"cancel"}"""), "${socket.sentTexts}")
            assertEquals(1000, socket.closeCode)
        }
}

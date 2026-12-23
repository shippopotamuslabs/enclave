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
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.io.IOException

/**
 * Relay media-stream tests (ENC-1167): MP3 chunks pipe to the reader in
 * order, mid-stream relay failures surface as typed-cause IOExceptions,
 * and closing the stream cancels the relay session.
 */
class RelayMediaStreamServiceTest {
    private val sockets = mutableListOf<StubRelaySocket>()

    private val socketFactory =
        RelaySocketFactory { _, listener ->
            StubRelaySocket().also {
                it.listener = listener
                sockets += it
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

    private fun StubRelaySocket.startAndReady() {
        open()
        receiveText("""{"type":"ready","sessionId":"s-1","kind":"tts"}""")
    }

    @Test
    fun `openStream pipes mp3 chunks to the reader then ends at done`() =
        runBlocking {
            val stream =
                serviceWith().openStream(text = "hello", voice = "eve", modelId = null)
            assertEquals("audio/mpeg", stream.mimeType)
            val socket = sockets.single()
            socket.startAndReady()
            socket.receiveBytes(byteArrayOf(7, 8))
            socket.receiveBytes(byteArrayOf(9))
            socket.receiveText("""{"type":"done"}""")

            stream.stream.use { input ->
                assertArrayEquals(byteArrayOf(7, 8, 9), input.readBytes())
            }
        }

    @Test
    fun `mid-stream relay error surfaces as IOException with the typed cause`() =
        runBlocking {
            val stream =
                serviceWith().openStream(text = "hello", voice = "eve", modelId = null)
            val socket = sockets.single()
            socket.startAndReady()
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
    fun `unsupported voice throws typed from openStream without a socket`() =
        runBlocking {
            try {
                serviceWith().openStream(text = "hello", voice = "alloy", modelId = null)
                fail("expected UnsupportedVoice")
            } catch (e: SpeechRelayException.UnsupportedVoice) {
                assertEquals("alloy", e.voice)
            }
            assertTrue(sockets.isEmpty())
        }

    @Test
    fun `device-key xai throws VaultCredentialRequired from openStream without a socket`() =
        runBlocking {
            try {
                serviceWith(provider = ApiProvider.XAI, credential = TtsCredential.DeviceKey("alias-1"))
                    .openStream(text = "hello", voice = "eve", modelId = null)
                fail("expected VaultCredentialRequired")
            } catch (e: SpeechRelayException.VaultCredentialRequired) {
                assertTrue(true)
            }
            assertTrue(sockets.isEmpty())
        }

    @Test
    fun `closing the stream cancels the relay session`() =
        runBlocking {
            val stream =
                serviceWith().openStream(text = "hello", voice = "eve", modelId = null)
            val socket = sockets.single()
            socket.startAndReady()

            stream.stream.close()

            assertTrue(socket.sentTexts.contains("""{"type":"cancel"}"""), "${socket.sentTexts}")
            assertEquals(1000, socket.closeCode)
        }
}

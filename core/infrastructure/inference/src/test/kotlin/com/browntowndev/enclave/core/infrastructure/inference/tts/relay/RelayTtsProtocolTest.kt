package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pins the client wire shapes against `relay/src/protocol.ts`: optional
 * keys are omitted (never null), and server frames parse to the sealed
 * set the client dispatches on.
 */
class RelayTtsProtocolTest {
    @Test
    fun `start frame without optional keys is exact`() {
        assertEquals(
            """{"type":"start","kind":"tts","idToken":"tok"}""",
            RelayTtsProtocol.startFrameJson(idToken = "tok", credentialId = null, voice = null),
        )
    }

    @Test
    fun `start frame with credential, voice, and model is exact`() {
        assertEquals(
            """{"type":"start","kind":"tts","idToken":"tok","credentialId":"cred-9","voice":"ara","model":"tts-1"}""",
            RelayTtsProtocol.startFrameJson(idToken = "tok", credentialId = "cred-9", voice = "ara", model = "tts-1"),
        )
    }

    @Test
    fun `text and cancel frames are exact`() {
        assertEquals(
            """{"type":"text","text":"hello world"}""",
            RelayTtsProtocol.textFrameJson(text = "hello world"),
        )
        assertEquals("""{"type":"cancel"}""", RelayTtsProtocol.cancelFrameJson())
    }

    @Test
    fun `server frames parse to the sealed set`() {
        assertEquals(
            RelayServerFrame.Ready(TtsAudioFormat.MP3),
            RelayTtsProtocol.parseServerFrame("""{"type":"ready","sessionId":"s-1","kind":"tts"}"""),
        )
        assertEquals(
            RelayServerFrame.Ready(TtsAudioFormat.PCM16_24K),
            RelayTtsProtocol.parseServerFrame("""{"type":"ready","sessionId":"s-1","kind":"tts","format":"pcm16_24k"}"""),
        )
        assertEquals(
            RelayServerFrame.Malformed,
            RelayTtsProtocol.parseServerFrame("""{"type":"ready","sessionId":"s-1","kind":"tts","format":"ogg"}"""),
        )
        assertEquals(
            RelayServerFrame.Done,
            RelayTtsProtocol.parseServerFrame("""{"type":"done"}"""),
        )
        assertEquals(
            RelayServerFrame.Error("rate_limited"),
            RelayTtsProtocol.parseServerFrame("""{"type":"error","reason":"rate_limited"}"""),
        )
        assertEquals(
            RelayServerFrame.Unknown,
            RelayTtsProtocol.parseServerFrame("""{"type":"partial","text":"x"}"""),
        )
    }

    @Test
    fun `malformed server frames parse as Malformed`() {
        assertEquals(RelayServerFrame.Malformed, RelayTtsProtocol.parseServerFrame("not json"))
        assertEquals(RelayServerFrame.Malformed, RelayTtsProtocol.parseServerFrame("""{"type":"error"}"""))
        assertEquals(RelayServerFrame.Malformed, RelayTtsProtocol.parseServerFrame("""["done"]"""))
    }

    @Test
    fun `non-primitive type and reason values parse as Malformed without throwing`() {
        assertEquals(
            RelayServerFrame.Malformed,
            RelayTtsProtocol.parseServerFrame("""{"type":{"nested":"done"}}"""),
        )
        assertEquals(
            RelayServerFrame.Malformed,
            RelayTtsProtocol.parseServerFrame("""{"type":"error","reason":["rate_limited"]}"""),
        )
        assertEquals(
            RelayServerFrame.Malformed,
            RelayTtsProtocol.parseServerFrame("""{"type":["done"]}"""),
        )
    }

    @Test
    fun `relay error reasons map to typed failures`() {
        assertTrue(RelayTtsProtocol.mapErrorReason("unauthenticated") is ProvidedInferenceException.Unauthenticated)
        assertTrue(
            RelayTtsProtocol.mapErrorReason("entitlement_required") is ProvidedInferenceException.EntitlementRequired,
        )
        assertTrue(
            RelayTtsProtocol.mapErrorReason("allowance_exhausted") is ProvidedInferenceException.AllowanceExhausted,
        )
        assertTrue(RelayTtsProtocol.mapErrorReason("rate_limited") is ProvidedInferenceException.RateLimited)
        assertTrue(
            RelayTtsProtocol.mapErrorReason("credential_not_found") is SpeechRelayException.CredentialNotFound,
        )
        assertTrue(
            RelayTtsProtocol.mapErrorReason("unsupported_provider") is SpeechRelayException.UnsupportedProvider,
        )
        assertTrue(
            RelayTtsProtocol.mapErrorReason("provider-not-provided") is SpeechRelayException.ProviderNotProvided,
        )
        val unconfigured = RelayTtsProtocol.mapErrorReason("cloud-unconfigured")
        assertEquals(503, (unconfigured as ProvidedInferenceException.Upstream).status)
        assertEquals("cloud-unconfigured", unconfigured.code)
        assertTrue(RelayTtsProtocol.mapErrorReason("protocol") is SpeechRelayException.ProtocolFailure)
        assertTrue(
            RelayTtsProtocol.mapErrorReason("protocol-timeout") is SpeechRelayException.ProtocolFailure,
        )
        val unavailable = RelayTtsProtocol.mapErrorReason("provider-unavailable")
        assertEquals(1011, (unavailable as ProvidedInferenceException.Upstream).status)
        assertEquals("provider-unavailable", unavailable.code)
        val unknown = RelayTtsProtocol.mapErrorReason("something_new")
        assertEquals("something_new", (unknown as ProvidedInferenceException.Upstream).code)
    }
}

package com.browntowndev.enclave.core.infrastructure.inference.speech

import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import kotlin.test.assertNotNull
import org.junit.jupiter.api.Test

/**
 * Wire-shape tests mirroring `relay/src/protocol.ts` (ENC-1166): exact
 * start-frame field names and tolerant relay-frame parsing.
 */
class RelaySttProtocolTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonObject.primitive(name: String): JsonPrimitive {
        val element = assertNotNull(this[name], "missing field $name")
        return assertNotNull(element as? JsonPrimitive, "field $name is not primitive")
    }

    private fun startFrame(credentialId: String? = null) =
        json
            .parseToJsonElement(RelaySttProtocol.encodeStart("tok-1", credentialId))
            .let { assertNotNull(it as? JsonObject) }

    @Test
    fun `start frame carries type kind and idToken and omits absent credentialId`() {
        val frame = startFrame()

        assertEquals("start", frame.primitive("type").content)
        assertEquals("stt", frame.primitive("kind").content)
        assertEquals("tok-1", frame.primitive("idToken").content)
        assertFalse(frame.containsKey("credentialId"))
        assertFalse(frame.containsKey("keywords"))
        assertFalse(frame.containsKey("voice"))
    }

    @Test
    fun `start frame threads credentialId when present`() {
        assertEquals("cred-1", startFrame(credentialId = "cred-1").primitive("credentialId").content)
    }

    @Test
    fun `finish and cancel frames are exact payload-free shapes`() {
        assertEquals("""{"type":"finish"}""", RelaySttProtocol.FINISH_FRAME)
        assertEquals("""{"type":"cancel"}""", RelaySttProtocol.CANCEL_FRAME)
    }

    @Test
    fun `wire reasons map once to typed failures`() {
        assertEquals(StreamingSttFailure.UNAUTHENTICATED, RelaySttProtocol.failureForWire("unauthenticated"))
        assertEquals(StreamingSttFailure.ENTITLEMENT_REQUIRED, RelaySttProtocol.failureForWire("entitlement_required"))
        assertEquals(StreamingSttFailure.RATE_LIMITED, RelaySttProtocol.failureForWire("rate_limited"))
        assertEquals(StreamingSttFailure.PROVIDER_RATE_LIMITED, RelaySttProtocol.failureForWire("provider-rate-limited"))
        assertEquals(StreamingSttFailure.ALLOWANCE_EXHAUSTED, RelaySttProtocol.failureForWire("allowance_exhausted"))
        assertEquals(StreamingSttFailure.CREDENTIAL_NOT_FOUND, RelaySttProtocol.failureForWire("credential_not_found"))
        assertEquals(StreamingSttFailure.CLOUD_UNCONFIGURED, RelaySttProtocol.failureForWire("cloud-unconfigured"))
        assertEquals(StreamingSttFailure.PROTOCOL, RelaySttProtocol.failureForWire("protocol"))
        assertEquals(StreamingSttFailure.PROTOCOL_TIMEOUT, RelaySttProtocol.failureForWire("protocol-timeout"))
        assertEquals(StreamingSttFailure.PROVIDER_UNAVAILABLE, RelaySttProtocol.failureForWire("provider-unavailable"))
        assertEquals(StreamingSttFailure.PROVIDER_INVALID, RelaySttProtocol.failureForWire("provider-invalid"))
        assertEquals(StreamingSttFailure.EMPTY_TRANSCRIPT, RelaySttProtocol.failureForWire("empty-transcript"))
        assertEquals(StreamingSttFailure.INTERNAL, RelaySttProtocol.failureForWire("internal"))
        assertEquals(StreamingSttFailure.UNAVAILABLE, RelaySttProtocol.failureForWire("some-future-reason"))
    }

    @Test
    fun `parses ready partial final done and error frames`() {
        assertEquals(
            RelayFrame.Ready,
            RelaySttProtocol.parse("""{"type":"ready","sessionId":"s-1","kind":"stt"}"""),
        )
        assertEquals(
            RelayFrame.Partial("hel"),
            RelaySttProtocol.parse("""{"type":"partial","text":"hel"}"""),
        )
        assertEquals(
            RelayFrame.Final("hello world"),
            RelaySttProtocol.parse("""{"type":"final","text":"hello world"}"""),
        )
        assertEquals(RelayFrame.Done, RelaySttProtocol.parse("""{"type":"done"}"""))
        assertEquals(
            RelayFrame.Error(StreamingSttFailure.UNAUTHENTICATED),
            RelaySttProtocol.parse("""{"type":"error","reason":"unauthenticated"}"""),
        )
        assertEquals(
            RelayFrame.Error(StreamingSttFailure.ALLOWANCE_EXHAUSTED),
            RelaySttProtocol.parse("""{"type":"error","reason":"allowance_exhausted"}"""),
        )
        assertEquals(
            RelayFrame.Error(StreamingSttFailure.PROVIDER_UNAVAILABLE),
            RelaySttProtocol.parse("""{"type":"error","reason":"provider-unavailable"}"""),
        )
        assertEquals(
            RelayFrame.Error(StreamingSttFailure.UNAVAILABLE),
            RelaySttProtocol.parse("""{"type":"error","reason":"future_reason"}"""),
        )
    }

    @Test
    fun `unknown and malformed frames are tolerated as Unknown`() {
        assertEquals(RelayFrame.Unknown, RelaySttProtocol.parse("""{"type":"futureThing","x":1}"""))
        assertEquals(RelayFrame.Unknown, RelaySttProtocol.parse("""{"sessionId":"s-1"}"""))
        assertEquals(RelayFrame.Unknown, RelaySttProtocol.parse("not json"))
        assertEquals(RelayFrame.Unknown, RelaySttProtocol.parse("""{"type":"partial"}"""))
        assertEquals(RelayFrame.Unknown, RelaySttProtocol.parse("""{"type":"error"}"""))
        assertEquals(RelayFrame.Unknown, RelaySttProtocol.parse("""{"type":"ready","kind":"stt"}"""))
        assertEquals(RelayFrame.Unknown, RelaySttProtocol.parse("[]"))
        assertEquals(RelayFrame.Unknown, RelaySttProtocol.parse("null"))
    }

    @Test
    fun `endpoint constant is the deployed relay realtime path`() {
        assertEquals(
            "wss://enclave-speech-relay-849232019603.us-central1.run.app/v1/speech/realtime",
            RelaySttProtocol.RELAY_STT_ENDPOINT_URL,
        )
        assertEquals(16_000, RelaySttProtocol.SAMPLE_RATE_HZ)
    }
}

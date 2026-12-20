package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * ENC-791 slice 4 spec tests for the unified `JsonObject.stringOrNull`.
 *
 * These started as characterization pins: the telemetry copy used
 * `jsonPrimitive` and THREW on nested object/array values while the three
 * profile-parser copies returned null. The shared definition uses the parser
 * copies' safe-cast behavior, so a malformed payload field now decodes as
 * null; these tests assert that intended behavior and are untagged.
 */
class StringOrNullDedupTest {
    private fun inferenceEntity(payloadJson: String) =
        TelemetryEventEntity(
            id = "evt-char",
            eventType = "INFERENCE_OUTCOME",
            timestampMs = 5L,
            severity = "WARNING",
            payloadJson = payloadJson,
        )

    private fun basePayload(errorMessageJson: String): String =
        """
        {
          "eventId": "evt-char",
          "timestampMs": 5,
          "provider": "OpenAI",
          "modelId": "gpt-test",
          "latencyMs": 10,
          "success": false,
          "errorMessage": $errorMessageJson,
          "severity": "WARNING"
        }
        """.trimIndent()

    private fun decodedErrorMessage(payloadJson: String): String? =
        (inferenceEntity(payloadJson).decode() as TelemetryDecodeResult.Decoded)
            .event
            .let { (it as InferenceOutcome).errorMessage }

    @Test
    fun `stringOrNull returns the string value for a primitive`() {
        assertEquals("rate limited", decodedErrorMessage(basePayload("\"rate limited\"")))
    }

    @Test
    fun `stringOrNull returns null for a missing key and for JsonNull`() {
        assertNull(decodedErrorMessage(basePayload("null").replace("\"errorMessage\": null,", "")))
        assertNull(decodedErrorMessage(basePayload("null")))
    }

    @Test
    fun `stringOrNull returns null for a nested object value`() {
        assertNull(decodedErrorMessage(basePayload("""{"detail": "boom"}""")))
    }

    @Test
    fun `stringOrNull returns null for a nested array value`() {
        assertNull(decodedErrorMessage(basePayload("""["boom"]""")))
    }
}

package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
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
 *
 * ENC-1283: migrated from deleted `errorMessage` to `errorType`, which still
 * reads through `JsonObject.stringOrNull("errorType")`.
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

    private fun basePayload(errorTypeJson: String): String =
        """
        {
          "eventId": "evt-char",
          "timestampMs": 5,
          "provider": "OpenAI",
          "modelId": "gpt-test",
          "latencyMs": 10,
          "success": false,
          "errorType": $errorTypeJson,
          "severity": "WARNING"
        }
        """.trimIndent()

    private fun decodedErrorType(payloadJson: String): OperationErrorType? =
        (inferenceEntity(payloadJson).decode() as TelemetryDecodeResult.Decoded)
            .event
            .let { (it as InferenceOutcome).errorType }

    @Test
    fun `stringOrNull returns the string value for a primitive`() {
        assertEquals(OperationErrorType.RATE_LIMITED, decodedErrorType(basePayload("\"rate_limited\"")))
    }

    @Test
    fun `stringOrNull returns null for a missing key and for JsonNull`() {
        assertNull(decodedErrorType(basePayload("null").replace("\"errorType\": null,", "")))
        assertNull(decodedErrorType(basePayload("null")))
    }

    @Test
    fun `stringOrNull returns null for a nested object value`() {
        assertNull(decodedErrorType(basePayload("""{"detail": "boom"}""")))
    }

    @Test
    fun `stringOrNull returns null for an array value`() {
        assertNull(decodedErrorType(basePayload("""["a", "b"]""")))
    }
}

package com.browntowndev.enclave.core.data.remote.telemetry

import com.browntowndev.enclave.core.data.local.TelemetryEventEntity
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TelemetryOtlpJsonEncoderTest {
    @Test
    fun `buildExportLogsRequest uses OTLP resourceLogs envelope`() {
        val payload =
            TelemetryOtlpJsonEncoder.buildExportLogsRequest(
                listOf(
                    TelemetryEventEntity(
                        id = "evt-1",
                        eventType = "InferenceOutcome",
                        payloadJson = "{}",
                        severity = "INFO",
                        timestampMs = 1716854400000L,
                    ),
                ),
            )
        assertTrue(payload.contains("resourceLogs"))
        assertTrue(payload.contains("enclave.event.id"))
        assertTrue(payload.contains("evt-1"))
        assertTrue(payload.contains("device.manufacturer"))
        assertTrue(payload.contains("device.model.name"))
    }
}

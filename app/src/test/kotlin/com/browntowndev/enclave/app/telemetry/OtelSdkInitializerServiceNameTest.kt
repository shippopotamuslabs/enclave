package com.browntowndev.enclave.app.telemetry

import io.opentelemetry.api.common.AttributeKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OtelSdkInitializerServiceNameTest {
    @Test
    fun `sdk resource carries the single service name constant`() {
        val attributes = telemetryServiceNameAttributes()

        assertEquals("enclave", TELEMETRY_SERVICE_NAME)
        assertEquals(
            TELEMETRY_SERVICE_NAME,
            attributes[AttributeKey.stringKey("service.name")],
        )
    }
}

package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ExceptionRecordFactoryTest {
    @Test
    fun `create with detailed tracking enabled preserves diagnostic fields`() {
        val throwable = IllegalStateException("secret exception")
        val record =
            ExceptionRecordFactory.create(
                tag = "ChatRepo",
                message = "failed for user@example.com",
                throwable = throwable,
            )

        assertEquals("ChatRepo", record.tag)
        assertEquals("failed for user@example.com", record.message)
        assertEquals(throwable::class.java.name, record.throwableType)
        assertEquals(TelemetrySeverity.ERROR, record.severity)
        assert(record.stackTrace.contains("IllegalStateException"))
    }
}

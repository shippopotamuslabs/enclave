package com.browntowndev.enclave.domain.telemetry

import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.testing.FakeLoggingPort
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import kotlin.reflect.full.declaredFunctions
import kotlin.reflect.jvm.javaMethod

/**
 * TELEMETRY-001 TDD Red — domain layer scenarios TEL-049, TEL-057.
 */
class Telemetry001DomainTddRedTest {
    @Test
    fun `TEL-049 LoggingPort interface no longer declares recordException method`() {
        // ENC-281: local methods live on LocalLoggingPort, which
        // LoggingPort extends; the composite surface is unchanged.
        val localNames =
            LocalLoggingPort::class
                .declaredFunctions
                .mapNotNull { it.javaMethod?.name }
                .toSet()
        val methodNames =
            LoggingPort::class
                .declaredFunctions
                .mapNotNull { it.javaMethod?.name }
                .toSet()
        assertEquals(setOf("debug", "info", "warning", "error"), localNames)
        assertEquals(setOf("recordExceptionalFailure"), methodNames)
        assertFalse((localNames + methodNames).contains("recordException"))
    }

    @Test
    fun `TEL-057 Test fakes no longer override recordException`() {
        val fakeClasses = listOf(FakeLoggingPort::class)
        fakeClasses.forEach { fakeClass ->
            val methodNames =
                fakeClass.declaredFunctions
                    .mapNotNull { it.javaMethod?.name }
                    .toSet()
            assertFalse(
                methodNames.contains("recordException"),
                "${fakeClass.simpleName} must not declare recordException",
            )
        }
    }
}

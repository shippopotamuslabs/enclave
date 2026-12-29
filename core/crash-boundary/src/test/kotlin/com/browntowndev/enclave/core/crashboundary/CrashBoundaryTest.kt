package com.browntowndev.enclave.core.crashboundary

import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class CrashBoundaryTest {
    @Test
    fun `UnexpectedFailure accepts EXCEPTIONAL reasons`() {
        val failure =
            UnexpectedFailure(
                site = BoundarySite.VIEW_MODEL,
                operation = OperationName("chat.send"),
                reason = OperationErrorType.UNKNOWN,
                throwable = IllegalStateException("boom"),
                correlationId = CorrelationId("AB3D-EFGH"),
            )

        assertEquals(BoundarySite.VIEW_MODEL, failure.site)
        assertEquals(FailureClassification.EXCEPTIONAL, failure.reason.failureClass)
        assertEquals(CorrelationId("AB3D-EFGH"), failure.correlationId)

        val unexpected =
            UnexpectedFailure(
                site = BoundarySite.WORKER,
                operation = OperationName("cloud.sync"),
                reason = OperationErrorType.UNEXPECTED_FAILURE,
                throwable = RuntimeException("fatal"),
            )
        assertEquals(OperationErrorType.UNEXPECTED_FAILURE, unexpected.reason)
    }

    @Test
    fun `UnexpectedFailure rejects every EXPECTED reason`() {
        OperationErrorType.entries
            .filter { it.failureClass == FailureClassification.EXPECTED }
            .forEach { expectedType ->
                assertThrows(IllegalArgumentException::class.java) {
                    UnexpectedFailure(
                        site = BoundarySite.GLOBAL_HANDLER,
                        operation = OperationName("model.download"),
                        reason = expectedType,
                        throwable = IllegalStateException("should reject"),
                    )
                }
            }
    }
}

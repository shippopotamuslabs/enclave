package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * ENC-275: the ServiceLoader-created handler routes uncaught coroutine
 * failures to the attached shell handler exactly once; without a sink it
 * keeps the former recorder/log fallback, and cancellation records nothing.
 */
class GlobalErrorHandlerTest {
    private val errorHandler = FakeViewModelErrorHandler()
    private val handler = GlobalErrorHandler()

    @BeforeEach
    fun setUp() {
        GlobalErrorHandler.detach()
    }

    @AfterEach
    fun tearDown() {
        GlobalErrorHandler.detach()
    }

    @Test
    fun `attached sink receives one exceptional report for the thrown failure`() {
        GlobalErrorHandler.attach(errorHandler)
        val failure = RuntimeException("boom")

        handler.handleException(EmptyCoroutineContext, failure)

        assertEquals(1, errorHandler.handledRequests.size)
        val request = errorHandler.handledRequests.single()
        assertEquals("app.uncaught", request.operationName)
        assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
        assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
        assertSame(failure, request.cause)
    }

    @Test
    fun `attached sink maps a typed cause to its concrete error type`() {
        GlobalErrorHandler.attach(errorHandler)

        handler.handleException(EmptyCoroutineContext, java.net.SocketTimeoutException("slow"))

        val request = errorHandler.handledRequests.single()
        assertEquals("app.uncaught", request.operationName)
        assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, request.errorType)
    }

    @Test
    fun `sink attached once reaches a second handler instance`() {
        GlobalErrorHandler.attach(errorHandler)

        GlobalErrorHandler().handleException(EmptyCoroutineContext, RuntimeException("other instance"))

        assertEquals(1, errorHandler.handledRequests.size)
        assertEquals("app.uncaught", errorHandler.handledRequests.single().operationName)
    }

    @Test
    fun `cancellation records nothing even when attached`() {
        GlobalErrorHandler.attach(errorHandler)

        handler.handleException(EmptyCoroutineContext, CancellationException("cancelled"))

        assertTrue(errorHandler.handledRequests.isEmpty())
    }

    @Test
    fun `unattached handler records nothing at the shell handler`() {
        handler.handleException(EmptyCoroutineContext, RuntimeException("unattached"))

        assertTrue(errorHandler.handledRequests.isEmpty())
    }

    @Test
    fun `unattached cancellation records nothing`() {
        handler.handleException(EmptyCoroutineContext, CancellationException("cancelled"))

        assertTrue(errorHandler.handledRequests.isEmpty())
    }
}

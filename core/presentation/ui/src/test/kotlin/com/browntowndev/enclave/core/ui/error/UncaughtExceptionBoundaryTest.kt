package com.browntowndev.enclave.core.ui.error

import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class UncaughtExceptionBoundaryTest {
    private data class Recorded(val tag: String, val message: String, val throwable: Throwable)
    private data class Chained(val thread: Thread, val throwable: Throwable)

    @Test
    fun `records exceptional failure exactly once and chains to previous handler`() {
        val recorded = mutableListOf<Recorded>()
        val chained = mutableListOf<Chained>()
        val boundary = UncaughtExceptionBoundary(
            recordExceptionalFailure = { tag, message, throwable -> recorded += Recorded(tag, message, throwable) },
            previousHandler = Thread.UncaughtExceptionHandler { thread, throwable -> chained += Chained(thread, throwable) },
        )
        val thread = Thread("worker-1")
        val failure = RuntimeException("boom")

        boundary.uncaughtException(thread, failure)

        assertEquals(listOf(Recorded("UncaughtExceptionBoundary", "Uncaught exception on thread worker-1", failure)), recorded)
        assertEquals(listOf(Chained(thread, failure)), chained)
    }

    @Test
    fun `cancellation records nothing and still chains`() {
        val recorded = mutableListOf<Recorded>()
        val chained = mutableListOf<Chained>()
        val boundary = UncaughtExceptionBoundary(
            recordExceptionalFailure = { tag, message, throwable -> recorded += Recorded(tag, message, throwable) },
            previousHandler = Thread.UncaughtExceptionHandler { thread, throwable -> chained += Chained(thread, throwable) },
        )
        val thread = Thread("worker-2")
        val cancellation = CancellationException("cancelled")

        boundary.uncaughtException(thread, cancellation)

        assertEquals(emptyList<Recorded>(), recorded)
        assertEquals(listOf(Chained(thread, cancellation)), chained)
    }

    @Test
    fun `recorder failure does not prevent chaining to previous handler`() {
        val chained = mutableListOf<Chained>()
        val boundary = UncaughtExceptionBoundary(
            recordExceptionalFailure = { _, _, _ -> throw IllegalStateException("recorder down") },
            previousHandler = Thread.UncaughtExceptionHandler { thread, throwable -> chained += Chained(thread, throwable) },
        )
        val thread = Thread("worker-3")
        val failure = RuntimeException("boom")

        boundary.uncaughtException(thread, failure)

        assertEquals(listOf(Chained(thread, failure)), chained)
    }
}

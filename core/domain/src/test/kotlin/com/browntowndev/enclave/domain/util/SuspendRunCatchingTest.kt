package com.browntowndev.enclave.domain.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SuspendRunCatchingTest {
    @Test
    fun `success returns value`() =
        runTest {
            val result = suspendRunCatching { 42 }

            assertTrue(result.isSuccess)
            assertEquals(42, result.getOrNull())
            assertNull(result.exceptionOrNull())
        }

    @Test
    fun `exception becomes failure with same throwable`() =
        runTest {
            val failure = IllegalStateException("broken")
            val result =
                suspendRunCatching {
                    delay(1)
                    throw failure
                }

            assertTrue(result.isFailure)
            assertSame(failure, result.exceptionOrNull())
        }

    @Test
    fun `CancellationException propagates unchanged`() =
        runTest {
            val cancellation = CancellationException("cancelled")
            val caught =
                try {
                    suspendRunCatching {
                        delay(1)
                        throw cancellation
                    }
                    null
                } catch (e: CancellationException) {
                    e
                }

            assertSame(cancellation, caught)
        }

    @Test
    fun `Error becomes failure`() =
        runTest {
            val error = Error("boom")
            val result =
                suspendRunCatching {
                    throw error
                }

            assertTrue(result.isFailure)
            assertSame(error, result.exceptionOrNull())
        }
}

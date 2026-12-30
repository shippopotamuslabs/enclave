package com.browntowndev.enclave.core.ui.error

import app.cash.turbine.test
import com.browntowndev.enclave.core.crashboundary.BoundarySite
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.support.debuglog.DebugLogSink
import com.browntowndev.enclave.core.support.debuglog.DebugLogTestApi
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.testing.FakeCrashBoundary
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.telemetry.CorrelationIdGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelErrorHandlerImplTest {
    private lateinit var crashBoundary: FakeCrashBoundary
    private lateinit var testClock: TestClock
    private lateinit var telemetryPort: FakeTelemetry
    private lateinit var applicationScope: TestScope
    private lateinit var errorHandler: ViewModelErrorHandlerImpl

    @BeforeEach
    fun setup() {
        crashBoundary = FakeCrashBoundary()
        testClock = TestClock()
        telemetryPort = FakeTelemetry()
        applicationScope = TestScope()
        errorHandler =
            ViewModelErrorHandlerImpl(
                crashBoundary,
                testClock,
                OperationOutcomeEmitter(
                    telemetry = telemetryPort,
                    clock = testClock,
                ),
                applicationScope,
            )
    }

    @Test
    fun `expected failure warns locally, emits outcome, and shows copy with matching Ref`() =
        runTest {
            withRecordingDebugLog { sink ->
                val cause = RuntimeException("db error")
                val request =
                    ViewModelErrorRequest(
                        operationName = "chat.history.delete",
                        classification = FailureClassification.EXPECTED,
                        userMessage = "Failed to delete chat",
                        cause = cause,
                        devMessage = "Failed to delete chat",
                    )

                errorHandler.errorEvents.test {
                    errorHandler.handleError(request)
                    val message = awaitItem()
                    applicationScope.advanceUntilIdle()

                    assertEquals("Failed to delete chat (Ref: ${telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single().correlationId?.value})", message)
                    expectNoEvents()
                }

                val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
                assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
                assertEquals("chat.history.delete", outcome.operationName.value)
                assertTrue(isCorrelationId(outcome.correlationId?.value), "correlation id: ${outcome.correlationId}")
                val warning = sink.warningWithThrowableCalls.single()
                assertEquals("chat.history.delete", warning.tag)
                assertEquals("Failed to delete chat", warning.message)
                assertTrue(warning.throwable.message.orEmpty().contains("db error"))
                assertTrue(crashBoundary.recordedFailures.isEmpty())
                telemetryPort.assertNoEventsExceptOperationOutcomes()
            }
        }

    @Test
    fun `expected failure with blank user message shows generic copy with Ref`() =
        runTest {
            errorHandler.errorEvents.test {
                errorHandler.handleError(
                    ViewModelErrorRequest(
                        operationName = "settings.model.selection.resolve",
                        classification = FailureClassification.EXPECTED,
                        userMessage = "",
                        cause = RuntimeException("no selection"),
                    ),
                )
                val message = awaitItem()
                applicationScope.advanceUntilIdle()

                assertEquals("An unexpected error occurred (Ref: ${telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single().correlationId?.value})", message)
            }
        }

    @Test
    fun `exceptional failure records once, emits outcome, and shows only generic copy with Ref`() =
        runTest {
            withRecordingDebugLog { sink ->
                val cause = RuntimeException("invariant broken")
                val request =
                    ViewModelErrorRequest(
                        operationName = "app.initialize",
                        classification = FailureClassification.EXCEPTIONAL,
                        userMessage = "Failed to initialize models",
                        cause = cause,
                        devMessage = "Critical failure during app initialization",
                    )

                errorHandler.errorEvents.test {
                    errorHandler.handleError(request)
                    val message = awaitItem()
                    applicationScope.advanceUntilIdle()

                    assertEquals("An unexpected error occurred (Ref: ${telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single().correlationId?.value})", message)
                    expectNoEvents()
                }

                val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
                assertEquals(
                    listOf("app.initialize" to "Critical failure during app initialization"),
                    sink.errorCalls,
                )
                assertTrue(sink.errorWithThrowableCalls.single().throwable.message.orEmpty().contains("invariant broken"))
                assertEquals(
                    listOf(
                        UnexpectedFailure(
                            site = BoundarySite.VIEW_MODEL,
                            operation = OperationName("app.initialize"),
                            reason = OperationErrorType.UNEXPECTED_FAILURE,
                            throwable = cause,
                            correlationId = outcome.correlationId,
                        ),
                    ),
                    crashBoundary.recordedFailures,
                )
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
                assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
                assertTrue(isCorrelationId(outcome.correlationId?.value), "correlation id: ${outcome.correlationId}")
                telemetryPort.assertNoEventsExceptOperationOutcomes()
            }
        }

    @Test
    fun `exceptional failure without cause records a synthesized marker`() =
        runTest {
            withRecordingDebugLog { sink ->
                errorHandler.errorEvents.test {
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "app.initialize",
                            classification = FailureClassification.EXCEPTIONAL,
                            userMessage = "ignored",
                            devMessage = "no cause supplied",
                        ),
                    )
                    awaitItem()
                    applicationScope.advanceUntilIdle()
                }

                val recorded = crashBoundary.recordedFailures.single()
                assertEquals(BoundarySite.VIEW_MODEL, recorded.site)
                assertEquals(OperationName("app.initialize"), recorded.operation)
                assertEquals(OperationErrorType.UNEXPECTED_FAILURE, recorded.reason)
                assertTrue(recorded.throwable is IllegalStateException)
                assertTrue(recorded.throwable.message.orEmpty().contains("Missing cause"))
                assertEquals(1, sink.errorCalls.size)
                assertEquals(1, telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().size)
            }
        }

    @Test
    @OptIn(DebugLogTestApi::class)
    fun `exceptional failure preserves custom EXCEPTIONAL errorType and logs locally before crash boundary`() =
        runTest {
            val events = mutableListOf<String>()
            val recordingSink =
                object : DebugLogSink {
                    override fun d(
                        tag: String,
                        message: String,
                    ) = Unit

                    override fun i(
                        tag: String,
                        message: String,
                    ) = Unit

                    override fun w(
                        tag: String,
                        message: String,
                        throwable: Throwable?,
                    ) = Unit

                    override fun e(
                        tag: String,
                        message: String,
                        throwable: Throwable?,
                    ) {
                        events += "log:$tag:$message"
                    }
                }
            val recordingBoundary =
                object : com.browntowndev.enclave.core.crashboundary.CrashBoundary {
                    var recorded: UnexpectedFailure? = null

                    override fun recordUnexpected(failure: UnexpectedFailure) {
                        events += "boundary:${failure.reason.code}"
                        recorded = failure
                    }
                }
            val handler =
                ViewModelErrorHandlerImpl(
                    recordingBoundary,
                    testClock,
                    OperationOutcomeEmitter(
                        telemetry = telemetryPort,
                        clock = testClock,
                    ),
                    applicationScope,
                )
            val cause = IllegalStateException("unknown invariant")

            val previousSink = DebugLog.setSinkForTesting(recordingSink)
            try {
                handler.errorEvents.test {
                    handler.handleError(
                        ViewModelErrorRequest(
                            operationName = "sync.state.verify",
                            classification = FailureClassification.EXCEPTIONAL,
                            userMessage = "ignored",
                            cause = cause,
                            errorType = OperationErrorType.UNKNOWN,
                            devMessage = "unknown invariant",
                        ),
                    )
                    awaitItem()
                    applicationScope.advanceUntilIdle()
                }
            } finally {
                DebugLog.setSinkForTesting(previousSink)
            }

            assertEquals(listOf("log:sync.state.verify:unknown invariant", "boundary:unknown"), events)
            assertEquals(OperationErrorType.UNKNOWN, recordingBoundary.recorded?.reason)
            assertEquals(OperationErrorType.UNKNOWN, telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single().errorType)
        }

    @Test
    fun `cancellation is silent - no record, no outcome, no UI event`() =
        runTest {
            withRecordingDebugLog { sink ->
                errorHandler.errorEvents.test {
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "chat.inference.generate",
                            classification = FailureClassification.EXCEPTIONAL,
                            userMessage = "Failed",
                            cause = CancellationException("Cancelled"),
                        ),
                    )
                    applicationScope.advanceUntilIdle()
                    expectNoEvents()
                }

                assertTrue(sink.warningCalls.isEmpty())
                assertTrue(crashBoundary.recordedFailures.isEmpty())
                assertTrue(telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().isEmpty())
            }
        }

    @Test
    fun `debounce suppresses only the UI event - recording and outcomes still fire`() =
        runTest {
            withRecordingDebugLog { sink ->
                val cause = RuntimeException("db error")
                val request =
                    ViewModelErrorRequest(
                        operationName = "chat.history.delete",
                        classification = FailureClassification.EXPECTED,
                        userMessage = "Failed to delete chat",
                        cause = cause,
                        devMessage = "Failed to delete chat",
                    )

                errorHandler.errorEvents.test {
                    errorHandler.handleError(request)
                    errorHandler.handleError(request)
                    errorHandler.handleError(request)
                    applicationScope.advanceUntilIdle()

                    val message = awaitItem()
                    assertTrue(message.startsWith("Failed to delete chat (Ref: "))
                    expectNoEvents()
                }

                assertEquals(3, sink.warningWithThrowableCalls.size)
                assertEquals(3, telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().size)
            }
        }

    @Test
    fun `ui events resume after the debounce interval`() =
        runTest {
            val request =
                ViewModelErrorRequest(
                    operationName = "chat.history.delete",
                    classification = FailureClassification.EXPECTED,
                    userMessage = "Failed to delete chat",
                    cause = RuntimeException("db error"),
                    devMessage = "Failed to delete chat",
                )

            errorHandler.errorEvents.test {
                errorHandler.handleError(request)
                assertTrue(awaitItem().startsWith("Failed to delete chat (Ref: "))

                testClock.advanceTime(5100)
                errorHandler.handleError(request)
                assertTrue(awaitItem().startsWith("Failed to delete chat (Ref: "))
                applicationScope.advanceUntilIdle()
            }

            assertEquals(2, telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().size)
        }

    @Test
    fun `coroutineExceptionHandler routes to the exceptional path with Ref`() =
        runTest {
            val throwable = RuntimeException("Coroutine exception")

            errorHandler.errorEvents.test {
                val handler =
                    errorHandler.coroutineExceptionHandler(
                        operationName = "chat.message.send",
                        devMessage = "Failed to send message",
                        userMessage = "Could not send message. Please try again.",
                    )
                // Root scope mirrors viewModelScope.launch(handler) — handler consumes the failure.
                CoroutineScope(handler).launch {
                    throw throwable
                }
                advanceUntilIdle()

                val message = awaitItem()
                applicationScope.advanceUntilIdle()
                assertTrue(message.startsWith("An unexpected error occurred (Ref: "))
                expectNoEvents()
            }

            assertEquals(
                listOf(
                    UnexpectedFailure(
                        site = BoundarySite.VIEW_MODEL,
                        operation = OperationName("chat.message.send"),
                        reason = OperationErrorType.UNEXPECTED_FAILURE,
                        throwable = throwable,
                        correlationId = CorrelationId(telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single().correlationId!!.value),
                    ),
                ),
                crashBoundary.recordedFailures,
            )
            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
        }

    @Test
    fun `emit failure is surfaced as a local warning, not swallowed`() =
        runTest {
            withRecordingDebugLog { sink ->
                telemetryPort.emitFailure = IllegalStateException("db exploded")

                errorHandler.errorEvents.test {
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "chat.history.delete",
                            classification = FailureClassification.EXPECTED,
                            userMessage = "Failed to delete chat",
                            cause = RuntimeException("db error"),
                            devMessage = "Failed to delete chat",
                        ),
                    )
                    awaitItem()
                    applicationScope.advanceUntilIdle()
                }

                assertTrue(
                    sink.warningCalls.any {
                        it.first == "ViewModelErrorHandler" && it.second.contains("Failed to emit operation outcome telemetry")
                    },
                    "warning calls: ${sink.warningCalls}",
                )
                assertTrue(telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().isEmpty())
            }
        }

    @Test
    fun `explicit error type is carried onto the outcome`() =
        runTest {
            errorHandler.errorEvents.test {
                errorHandler.handleError(
                    ViewModelErrorRequest(
                        operationName = "model.download",
                        classification = FailureClassification.EXPECTED,
                        userMessage = "Download failed",
                        cause = RuntimeException("checksum"),
                        errorType = OperationErrorType.SHA256_MISMATCH,
                        devMessage = "checksum mismatch",
                    ),
                )
                awaitItem()
                applicationScope.advanceUntilIdle()
            }

            assertEquals(OperationErrorType.SHA256_MISMATCH, telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single().errorType)
        }

    @Test
    fun `coroutineExceptionHandler carries fixed error type onto outcome`() =
        runTest {
            val throwable = IllegalArgumentException("bad input")

            errorHandler.errorEvents.test {
                val handler =
                    errorHandler.coroutineExceptionHandler(
                        operationName = "settings.general.theme.update",
                        devMessage = "Failed to update theme",
                        userMessage = "Failed to update theme",
                        classification = FailureClassification.EXPECTED,
                        errorTypeForCause = { OperationErrorType.VALIDATION_FAILED },
                    )
                CoroutineScope(handler).launch { throw throwable }
                advanceUntilIdle()
                awaitItem()
                applicationScope.advanceUntilIdle()
            }

            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("settings.general.theme.update", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
        }

    @Test
    fun `coroutineExceptionHandler maps cause to error type via mapper`() =
        runTest {
            val throwable = java.net.SocketTimeoutException("slow")

            errorHandler.errorEvents.test {
                val handler =
                    errorHandler.coroutineExceptionHandler(
                        operationName = "settings.providers.api.connection.test",
                        devMessage = "Failed to test API provider connection",
                        userMessage = "Connection test failed",
                        classification = FailureClassification.EXPECTED,
                        errorTypeForCause = { OperationErrorType.NETWORK_TIMEOUT },
                    )
                CoroutineScope(handler).launch { throw throwable }
                advanceUntilIdle()
                awaitItem()
                applicationScope.advanceUntilIdle()
            }

            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.NETWORK_TIMEOUT, outcome.errorType)
            assertNull(outcome.exceptionClass)
            assertNull(outcome.exceptionMessage)
        }

    @Test
    fun `exceptional failure attaches exception class and scrubbed message`() =
        runTest {
            errorHandler.errorEvents.test {
                errorHandler.handleError(
                    ViewModelErrorRequest(
                        operationName = "settings.github.connection.load",
                        classification = FailureClassification.EXCEPTIONAL,
                        userMessage = "ignored",
                        cause = IllegalStateException("bad token Bearer sk-proj-1234567890abcdef"),
                        errorType = OperationErrorType.UNEXPECTED_FAILURE,
                    ),
                )
                awaitItem()
                applicationScope.advanceUntilIdle()
            }

            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("java.lang.IllegalStateException", outcome.exceptionClass?.value)
            val scrubbed = outcome.exceptionMessage?.value
            assertTrue(scrubbed != null && scrubbed.contains("bad token"))
            assertTrue(scrubbed?.contains("sk-proj-1234567890abcdef") == false)
        }

    @Test
    fun `exceptional failure with null exception message still emits exception class`() =
        runTest {
            errorHandler.errorEvents.test {
                errorHandler.handleError(
                    ViewModelErrorRequest(
                        operationName = "settings.github.connection.load",
                        classification = FailureClassification.EXCEPTIONAL,
                        userMessage = "ignored",
                        cause = NullPointerException(),
                        errorType = OperationErrorType.UNEXPECTED_FAILURE,
                    ),
                )
                awaitItem()
                applicationScope.advanceUntilIdle()
            }

            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("java.lang.NullPointerException", outcome.exceptionClass?.value)
            assertNull(outcome.exceptionMessage)
        }

    private fun isCorrelationId(value: String?): Boolean {
        if (value == null) return false
        val alphabet = CorrelationIdGenerator.ALPHABET
        val pattern = "^[${Regex.escape(alphabet)}]{4}-[${Regex.escape(alphabet)}]{4}$"
        return pattern.toRegex().matches(value)
    }

}

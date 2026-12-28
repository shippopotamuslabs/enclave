package com.browntowndev.enclave.core.ui.error

import app.cash.turbine.test
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelErrorHandlerImplTest {
    private lateinit var loggingPort: FakeLoggingPort
    private lateinit var testClock: TestClock
    private lateinit var telemetryPort: FakeTelemetryEventPort
    private lateinit var applicationScope: TestScope
    private lateinit var errorHandler: ViewModelErrorHandlerImpl

    @BeforeEach
    fun setup() {
        loggingPort = FakeLoggingPort()
        testClock = TestClock()
        telemetryPort = FakeTelemetryEventPort()
        applicationScope = TestScope()
        errorHandler =
            ViewModelErrorHandlerImpl(
                loggingPort,
                testClock,
                OperationOutcomeEmitter(EmitOperationOutcomeUseCase(telemetryPort), testClock, loggingPort),
                applicationScope,
            )
    }

    @Test
    fun `expected failure warns locally, emits outcome, and shows copy with matching Ref`() =
        runTest {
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

                assertEquals("Failed to delete chat (Ref: ${telemetryPort.emittedOperationOutcomes.single().correlationId})", message)
                expectNoEvents()
            }

            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals("chat.history.delete", outcome.operationName)
            assertEquals("Failed to delete chat", outcome.errorMessage)
            assertTrue(isCorrelationId(outcome.correlationId), "correlation id: ${outcome.correlationId}")
            assertEquals(
                listOf(FakeLoggingPort.WarningCall("chat.history.delete", "Failed to delete chat", cause)),
                loggingPort.warningWithThrowableCalls,
            )
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            telemetryPort.assertNoEventsExceptOperationOutcomes()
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

                assertEquals("An unexpected error occurred (Ref: ${telemetryPort.emittedOperationOutcomes.single().correlationId})", message)
            }
        }

    @Test
    fun `exceptional failure records once, emits outcome, and shows only generic copy with Ref`() =
        runTest {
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

                assertEquals("An unexpected error occurred (Ref: ${telemetryPort.emittedOperationOutcomes.single().correlationId})", message)
                expectNoEvents()
            }

            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals(
                listOf(
                    FakeLoggingPort.ErrorCall(
                        "app.initialize",
                        "Critical failure during app initialization",
                        cause,
                        correlationId = outcome.correlationId,
                    ),
                ),
                loggingPort.exceptionalCalls,
            )
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals("Critical failure during app initialization", outcome.errorMessage)
            assertTrue(isCorrelationId(outcome.correlationId), "correlation id: ${outcome.correlationId}")
            telemetryPort.assertNoEventsExceptOperationOutcomes()
        }

    @Test
    fun `exceptional failure without cause records a synthesized marker`() =
        runTest {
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

            val (tag, message, throwable) = loggingPort.exceptionalCalls.single()
            assertEquals("app.initialize", tag)
            assertEquals("no cause supplied", message)
            assertTrue(throwable is IllegalStateException)
            assertTrue(throwable?.message.orEmpty().contains("Missing cause"))
            assertEquals(1, telemetryPort.emittedOperationOutcomes.size)
        }

    @Test
    fun `cancellation is silent - no record, no outcome, no UI event`() =
        runTest {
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

            assertTrue(loggingPort.warningCalls.isEmpty())
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            assertTrue(telemetryPort.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `debounce suppresses only the UI event - recording and outcomes still fire`() =
        runTest {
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

            assertEquals(3, loggingPort.warningWithThrowableCalls.size)
            assertEquals(3, telemetryPort.emittedOperationOutcomes.size)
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

            assertEquals(2, telemetryPort.emittedOperationOutcomes.size)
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
                    FakeLoggingPort.ErrorCall(
                        "chat.message.send",
                        "Failed to send message",
                        throwable,
                        correlationId = telemetryPort.emittedOperationOutcomes.single().correlationId,
                    ),
                ),
                loggingPort.exceptionalCalls,
            )
            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
        }

    @Test
    fun `emit failure is surfaced as a local warning, not swallowed`() =
        runTest {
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
                loggingPort.warningCalls.any {
                    it.first == "ViewModelErrorHandler" && it.second.contains("Failed to emit operation outcome telemetry")
                },
                "warning calls: ${loggingPort.warningCalls}",
            )
            assertTrue(telemetryPort.emittedOperationOutcomes.isEmpty())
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

            assertEquals(OperationErrorType.SHA256_MISMATCH, telemetryPort.emittedOperationOutcomes.single().errorType)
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

            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals("settings.general.theme.update", outcome.operationName)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertEquals("Failed to update theme", outcome.errorMessage)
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

            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.NETWORK_TIMEOUT, outcome.errorType)
            assertEquals("Failed to test API provider connection", outcome.errorMessage)
        }

    private fun isCorrelationId(value: String?): Boolean {
        if (value == null) return false
        val alphabet = CorrelationIdGenerator.ALPHABET
        val pattern = "^[${Regex.escape(alphabet)}]{4}-[${Regex.escape(alphabet)}]{4}$"
        return pattern.toRegex().matches(value)
    }

}

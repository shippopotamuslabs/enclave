package com.browntowndev.enclave.application.usecase.content

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.content.UserContentEnrollResult
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

/** Startup enroll wiring (ENC-1386): once per sign-in, fail-open, recorded via Telemetry. */
class ObserveUserContentEnrollUseCaseTest {
    private val authenticated = AuthState.Authenticated(UserProfile("uid-1", "User", "u@example.com", null))

    private fun makeUseCase(
        authManager: FakeAuthManager,
        contentPort: FakeUserContentPort,
        telemetry: FakeTelemetry,
    ): ObserveUserContentEnrollUseCase =
        ObserveUserContentEnrollUseCase(
            authManager = authManager,
            userContentPort = contentPort,
            telemetry = telemetry,
            clock = TestClock(),
            enrollRetryDelayMs = 0,
        )

    @Test
    fun `start enrolls once after sign-in and records success`() =
        runTest {
            val authManager = FakeAuthManager()
            val contentPort = FakeUserContentPort()
            val telemetry = FakeTelemetry()
            val collectionScope = TestScope(testScheduler)
            makeUseCase(authManager, contentPort, telemetry).start(collectionScope)
            collectionScope.advanceUntilIdle()
            assertEquals(0, contentPort.enrollCallCount)

            authManager.setAuthState(authenticated)
            collectionScope.advanceUntilIdle()

            assertEquals(1, contentPort.enrollCallCount)
            val outcomes = telemetry.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            assertEquals(USER_CONTENT_ENROLL_OPERATION, outcomes.single().operationName.value)
            assertEquals(OperationOutcomeKind.SUCCESS, outcomes.single().outcome)
        }

    @Test
    fun `repeated sign-in signal for same uid does not enroll again`() =
        runTest {
            val contentPort = FakeUserContentPort()
            val useCase = makeUseCase(FakeAuthManager(), contentPort, FakeTelemetry())

            useCase.onSignedIn("uid-1")
            useCase.onSignedIn("uid-1")

            assertEquals(1, contentPort.enrollCallCount)
        }

    @Test
    fun `enroll port throwing is swallowed and recorded as failure after retries`() =
        runTest {
            val authManager = FakeAuthManager()
            val contentPort = FakeUserContentPort().also { it.enrollException = IOException("boom") }
            val telemetry = FakeTelemetry()
            val collectionScope = TestScope(testScheduler)
            makeUseCase(authManager, contentPort, telemetry).start(collectionScope)

            authManager.setAuthState(authenticated)
            collectionScope.advanceUntilIdle()

            assertEquals(DEFAULT_MAX_ENROLL_ATTEMPTS, contentPort.enrollCallCount)
            val outcomes = telemetry.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.FAILURE, outcomes.single().outcome)
            assertEquals(OperationErrorType.UNKNOWN, outcomes.single().errorType)
        }

    @Test
    fun `enroll Failed result is recorded with its error type after retries`() =
        runTest {
            val contentPort =
                FakeUserContentPort().also {
                    it.enrollResult = UserContentEnrollResult.Failed(OperationErrorType.HTTP_5XX, 500)
                }
            val telemetry = FakeTelemetry()
            val useCase = makeUseCase(FakeAuthManager(), contentPort, telemetry)

            useCase.onSignedIn("uid-1")

            assertEquals(DEFAULT_MAX_ENROLL_ATTEMPTS, contentPort.enrollCallCount)
            val outcomes = telemetry.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.FAILURE, outcomes.single().outcome)
            assertEquals(OperationErrorType.HTTP_5XX, outcomes.single().errorType)
        }

    @Test
    fun `sign-out resets the attempt so next sign-in enrolls again`() =
        runTest {
            val authManager = FakeAuthManager()
            val contentPort = FakeUserContentPort()
            val collectionScope = TestScope(testScheduler)
            makeUseCase(authManager, contentPort, FakeTelemetry()).start(collectionScope)

            authManager.setAuthState(authenticated)
            collectionScope.advanceUntilIdle()
            authManager.setAuthState(AuthState.Unauthenticated)
            collectionScope.advanceUntilIdle()
            authManager.setAuthState(authenticated)
            collectionScope.advanceUntilIdle()

            assertEquals(2, contentPort.enrollCallCount)
        }

    @Test
    fun `failed enroll then enrolled in same sign-in records one success`() =
        runTest {
            val contentPort = FakeUserContentPort()
            contentPort.enrollResultQueue.add(UserContentEnrollResult.Failed(OperationErrorType.HTTP_5XX, 500))
            contentPort.enrollResultQueue.add(UserContentEnrollResult.Enrolled(created = true))
            val telemetry = FakeTelemetry()
            val useCase = makeUseCase(FakeAuthManager(), contentPort, telemetry)

            useCase.onSignedIn("uid-1")

            assertEquals(2, contentPort.enrollCallCount)
            val outcomes = telemetry.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.SUCCESS, outcomes.single().outcome)
        }

    @Test
    fun `throwing enroll then enrolled in same sign-in records one success`() =
        runTest {
            val contentPort = FakeUserContentPort()
            contentPort.enrollExceptionQueue.add(IOException("boom"))
            contentPort.enrollResultQueue.add(UserContentEnrollResult.Enrolled(created = false))
            val telemetry = FakeTelemetry()
            val useCase = makeUseCase(FakeAuthManager(), contentPort, telemetry)

            useCase.onSignedIn("uid-1")

            assertEquals(2, contentPort.enrollCallCount)
            val outcomes = telemetry.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.SUCCESS, outcomes.single().outcome)
        }

    @Test
    fun `not signed in then enrolled in same sign-in records one success`() =
        runTest {
            val contentPort = FakeUserContentPort()
            contentPort.enrollResultQueue.add(UserContentEnrollResult.NotSignedIn)
            contentPort.enrollResultQueue.add(UserContentEnrollResult.Enrolled(created = true))
            val telemetry = FakeTelemetry()
            val useCase = makeUseCase(FakeAuthManager(), contentPort, telemetry)

            useCase.onSignedIn("uid-1")

            assertEquals(2, contentPort.enrollCallCount)
            val outcomes = telemetry.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.SUCCESS, outcomes.single().outcome)
        }

    @Test
    fun `all not signed in attempts record nothing`() =
        runTest {
            val contentPort =
                FakeUserContentPort().also { it.enrollResult = UserContentEnrollResult.NotSignedIn }
            val telemetry = FakeTelemetry()
            val useCase = makeUseCase(FakeAuthManager(), contentPort, telemetry)

            useCase.onSignedIn("uid-1")

            assertEquals(DEFAULT_MAX_ENROLL_ATTEMPTS, contentPort.enrollCallCount)
            assertTrue(telemetry.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `direct uid switch without sign-out enrolls the new uid`() =
        runTest {
            val contentPort = FakeUserContentPort()
            val useCase = makeUseCase(FakeAuthManager(), contentPort, FakeTelemetry())

            useCase.onSignedIn("uid-a")
            useCase.onSignedIn("uid-b")
            useCase.onSignedIn("uid-b")

            assertEquals(2, contentPort.enrollCallCount)
        }

    @Test
    fun `failed enroll stays unmarked so the next signal retries`() =
        runTest {
            val contentPort = FakeUserContentPort()
            contentPort.enrollResultQueue.add(UserContentEnrollResult.Failed(OperationErrorType.HTTP_5XX, 500))
            val useCase =
                ObserveUserContentEnrollUseCase(
                    authManager = FakeAuthManager(),
                    userContentPort = contentPort,
                    telemetry = FakeTelemetry(),
                    clock = TestClock(),
                    maxEnrollAttempts = 1,
                    enrollRetryDelayMs = 0,
                )

            useCase.onSignedIn("uid-1")
            assertEquals(1, contentPort.enrollCallCount)

            contentPort.enrollResultQueue.add(UserContentEnrollResult.Enrolled(created = true))
            useCase.onSignedIn("uid-1")

            assertEquals(2, contentPort.enrollCallCount)
        }

    @Test
    fun `cancelling enroll in flight propagates and records no outcome`() =
        runTest {
            val contentPort = FakeUserContentPort().also { it.enrollSuspendsUntilCancelled = true }
            val telemetry = FakeTelemetry()
            val useCase = makeUseCase(FakeAuthManager(), contentPort, telemetry)

            val deferred = async { useCase.onSignedIn("uid-1") }
            testScheduler.runCurrent()
            assertEquals(1, contentPort.enrollCallCount)

            deferred.cancel()
            deferred.join()

            assertTrue(deferred.isCancelled)
            assertTrue(telemetry.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `telemetry emit failure stays fail-open`() =
        runTest {
            val contentPort = FakeUserContentPort().also { it.enrollException = IOException("boom") }
            val telemetry = FakeTelemetry().also { it.emitFailure = IOException("telemetry down") }
            val useCase = makeUseCase(FakeAuthManager(), contentPort, telemetry)

            // Must not throw even though recording the failure itself fails.
            useCase.onSignedIn("uid-1")

            assertEquals(DEFAULT_MAX_ENROLL_ATTEMPTS, contentPort.enrollCallCount)
            assertTrue(telemetry.emittedOperationOutcomes.isEmpty())
        }
}

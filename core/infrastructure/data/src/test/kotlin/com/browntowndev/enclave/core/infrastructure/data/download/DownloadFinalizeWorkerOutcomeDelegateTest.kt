package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Pins the bounded failure tokens recorded by
 * [DownloadFinalizeWorkerOutcomeDelegate] (ENC-1187): the recorded
 * context is the only input to the single worker-level
 * `model.finalize` outcome, so these paths must carry the bounded
 * token plus the classified code — never the code alone and never a
 * raw message.
 */
class DownloadFinalizeWorkerOutcomeDelegateTest {
    private val logger = FakeLoggingPort()

    private fun delegate(runAttemptCount: Int = 0) =
        DownloadFinalizeWorkerOutcomeDelegate(
            logger = logger,
            runAttemptCount = runAttemptCount,
        )

    @Test
    @DisplayName("retry outcome records the finalize_retry token with the classified code")
    fun handleFinalizeOutcome_retry_recordsRetryTokenWithCode() {
        val recorder = WorkerFailureRecorder()
        val cause = SocketTimeoutException("read timed out at /secret/path")

        val result =
            delegate().handleFinalizeOutcome(
                outcome = FinalizeDownloadUseCase.Outcome.Retry(message = "fetch failed", cause = cause),
                recorder = recorder,
                sessionId = "session-1",
                requestKindStr = DownloadFinalizeWorker.REQUEST_INITIALIZE,
            )

        assertEquals(WorkerRunResult.Retry, result)
        val failure = recorder.pendingFailure
        assertNotNull(failure)
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, failure?.errorType)
        assertEquals("finalize_retry;network_timeout", failure?.boundedMessage)
        assertEquals(cause, failure?.throwable)
    }

    @Test
    @DisplayName("failure outcome records the finalize_failed token with the classified code")
    fun handleFinalizeOutcome_failure_recordsFailureTokenWithCode() {
        val recorder = WorkerFailureRecorder()

        val result =
            delegate().handleFinalizeOutcome(
                outcome =
                    FinalizeDownloadUseCase.Outcome.Failure(
                        message = "${FinalizeDownloadUseCase.ASSET_NOT_FOUND_MESSAGE_MARKER}: model-1",
                    ),
                recorder = recorder,
                sessionId = "session-1",
                requestKindStr = DownloadFinalizeWorker.REQUEST_RESTORE,
            )

        assertTrue(result is WorkerRunResult.Failure)
        val failure = recorder.pendingFailure
        assertNotNull(failure)
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, failure?.errorType)
        assertEquals("finalize_failed;resource_not_found", failure?.boundedMessage)
    }

    @Test
    @DisplayName("exception before max attempts retries with the attempt token")
    fun handleFinalizeException_retry_recordsAttemptToken() {
        val recorder = WorkerFailureRecorder()
        val cause = IOException("No space left on device")

        val result = delegate(runAttemptCount = 0).handleFinalizeException(cause, recorder)

        assertEquals(WorkerRunResult.Retry, result)
        val failure = recorder.pendingFailure
        assertNotNull(failure)
        assertEquals(OperationErrorType.INSUFFICIENT_STORAGE, failure?.errorType)
        assertEquals("insufficient_storage after 1 attempts", failure?.boundedMessage)
        assertEquals(cause, failure?.throwable)
    }

    @Test
    @DisplayName("exception at max attempts fails terminally with the attempt token")
    fun handleFinalizeException_terminal_recordsAttemptToken() {
        val recorder = WorkerFailureRecorder()

        val result =
            delegate(runAttemptCount = ModelConfig.MAX_RETRY_ATTEMPTS)
                .handleFinalizeException(IOException("No space left on device"), recorder)

        assertTrue(result is WorkerRunResult.Failure)
        val failure = recorder.pendingFailure
        assertNotNull(failure)
        assertEquals(OperationErrorType.INSUFFICIENT_STORAGE, failure?.errorType)
        assertEquals(
            "insufficient_storage after ${ModelConfig.MAX_RETRY_ATTEMPTS + 1} attempts",
            failure?.boundedMessage,
        )
    }

    @Test
    @DisplayName("failWithError records exactly the failure context it is handed")
    fun failWithError_recordsGivenFailureContext() {
        val recorder = WorkerFailureRecorder()
        val failure =
            WorkerFailureContext(OperationErrorType.VALIDATION_FAILED, "missing_session_id")

        val result =
            delegate().failWithError(
                recorder = recorder,
                errorMessage = "Missing required input: session",
                failure = failure,
            )

        assertTrue(result is WorkerRunResult.Failure)
        assertEquals(failure, recorder.pendingFailure)
    }
}

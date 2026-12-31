package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.application.port.content.BlobIntegrityException
import com.browntowndev.enclave.application.port.content.LegacyBlobNotConvertedException
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.google.firebase.firestore.FirebaseFirestoreException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension
import java.net.SocketTimeoutException

/**
 * Characterization pins for the sync failure classifiers in
 * [SyncPermissionDenied] (ENC-929): the typed Firestore signal anywhere in
 * the causal chain wins, permission denial maps to the terminal failure
 * result, and untyped failures fall through to the generic socket/IO
 * mapping (UNKNOWN when nothing matches).
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
@Tag("characterization")
class SyncPermissionDeniedTest {
    private fun firestore(code: FirebaseFirestoreException.Code) = FirebaseFirestoreException("firestore $code", code)

    @Test
    fun `permission denied maps to AUTH_NOT_ENTITLED and is permission denied`() {
        val error = firestore(FirebaseFirestoreException.Code.PERMISSION_DENIED)

        assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, error.syncOperationErrorType())
        assertTrue(error.isPermissionDenied())
    }

    @Test
    fun `typed firestore codes map to their bounded error types`() {
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            firestore(FirebaseFirestoreException.Code.UNAUTHENTICATED).syncOperationErrorType(),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            firestore(FirebaseFirestoreException.Code.NOT_FOUND).syncOperationErrorType(),
        )
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            firestore(FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED).syncOperationErrorType(),
        )
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            firestore(FirebaseFirestoreException.Code.UNAVAILABLE).syncOperationErrorType(),
        )
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            firestore(FirebaseFirestoreException.Code.DEADLINE_EXCEEDED).syncOperationErrorType(),
        )
        assertFalse(firestore(FirebaseFirestoreException.Code.UNAVAILABLE).isPermissionDenied())
    }

    @Test
    fun `typed signal in the cause chain wins over the wrapper`() {
        val wrapped =
            RuntimeException(
                "wrapper",
                firestore(FirebaseFirestoreException.Code.UNAUTHENTICATED),
            )

        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, wrapped.syncOperationErrorType())
        assertTrue(
            RuntimeException(
                "wrapper",
                firestore(FirebaseFirestoreException.Code.PERMISSION_DENIED),
            ).isPermissionDenied(),
        )
    }

    @Test
    fun `untyped failures fall through to the generic mapping`() {
        assertEquals(OperationErrorType.UNKNOWN, RuntimeException("boom").syncOperationErrorType())
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, SocketTimeoutException("slow").syncOperationErrorType())
        assertFalse(RuntimeException("boom").isPermissionDenied())
    }

    @Test
    fun `null throwable maps to UNKNOWN`() {
        val error: Throwable? = null

        assertEquals(OperationErrorType.UNKNOWN, error.syncOperationErrorType())
        assertFalse(error.isPermissionDenied())
    }

    @Test
    fun `toWorkerResult maps empty to success, denial to failure, other to retry`() {
        assertEquals(WorkerRunResult.success(), emptyList<Throwable>().toWorkerResult())
        assertEquals(
            WorkerRunResult.failure(),
            listOf<Throwable>(firestore(FirebaseFirestoreException.Code.PERMISSION_DENIED)).toWorkerResult(),
        )
        assertEquals(
            WorkerRunResult.retry(),
            listOf<Throwable>(RuntimeException("boom")).toWorkerResult(),
        )
    }

    @Test
    fun `blob integrity failures map to SHA256_MISMATCH and stop terminally`() {
        val error = BlobIntegrityException("hash mismatch")

        assertEquals(OperationErrorType.SHA256_MISMATCH, error.syncOperationErrorType())
        assertTrue(error.isTerminalSyncFailure())
        assertEquals(WorkerRunResult.failure(), listOf<Throwable>(error).toWorkerResult())
        assertEquals(
            OperationErrorType.SHA256_MISMATCH,
            RuntimeException("wrapper", error).syncOperationErrorType(),
        )
    }

    @Test
    fun `legacy not-converted failures stay non-terminal and retry`() {
        val error = LegacyBlobNotConvertedException("not converted yet")

        assertFalse(error.isTerminalSyncFailure())
        assertEquals(WorkerRunResult.retry(), listOf<Throwable>(error).toWorkerResult())
        assertEquals(
            OperationErrorType.UNKNOWN,
            RuntimeException("wrapper", error).syncOperationErrorType(),
        )
    }

    @Test
    fun `user content entitlement denial is terminal and transient 503 retries`() {
        val denied =
            UserContentException(
                errorType = OperationErrorType.AUTH_NOT_ENTITLED,
                message = "not entitled",
                httpStatus = 403,
            )
        assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, denied.syncOperationErrorType())
        assertTrue(denied.isTerminalSyncFailure())
        assertEquals(WorkerRunResult.failure(), listOf<Throwable>(denied).toWorkerResult())

        val transient =
            UserContentException(
                errorType = OperationErrorType.HTTP_5XX,
                message = "unavailable",
                httpStatus = 503,
            )
        assertEquals(OperationErrorType.HTTP_5XX, transient.syncOperationErrorType())
        assertFalse(transient.isTerminalSyncFailure())
        assertEquals(WorkerRunResult.retry(), listOf<Throwable>(transient).toWorkerResult())
    }

}

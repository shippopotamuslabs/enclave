package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.application.port.content.BlobIntegrityException
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.infrastructure.data.telemetry.causeChain
import com.browntowndev.enclave.core.infrastructure.data.telemetry.genericOperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.storage.StorageException

/**
 * True when any error in the causal chain is a server-side subscription denial:
 * Firestore / Functions `PERMISSION_DENIED`, or Storage `not-authorized`
 * ([StorageException.ERROR_NOT_AUTHORIZED]). Callers use this to stop cleanly
 * ([androidx.work.ListenableWorker.Result.failure]) instead of retrying forever
 * against a gate that will never open.
 */
internal fun Throwable?.isPermissionDenied(): Boolean {
    for (current in causeChain()) {
        val denied =
            when (current) {
                is FirebaseFirestoreException ->
                    current.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                is FirebaseFunctionsException ->
                    current.code == FirebaseFunctionsException.Code.PERMISSION_DENIED
                is StorageException ->
                    current.errorCode == StorageException.ERROR_NOT_AUTHORIZED
                else -> false
            }
        if (denied) return true
    }
    return false
}

/**
 * True when this failure must stop terminally instead of retrying:
 * a chunked-blob integrity failure ([BlobIntegrityException]; retrying
 * re-downloads the same tampered bytes) — the retryable legacy
 * not-converted type deliberately stays non-terminal here — a
 * user-content entitlement
 * denial ([UserContentException] with AUTH_NOT_ENTITLED or HTTP 403),
 * or a subscription permission denial ([isPermissionDenied]).
 */
internal fun Throwable?.isTerminalSyncFailure(): Boolean {
    for (current in causeChain()) {
        when (current) {
            is BlobIntegrityException -> return true
            is UserContentException ->
                if (current.errorType == OperationErrorType.AUTH_NOT_ENTITLED || current.httpStatus == HTTP_FORBIDDEN) {
                    return true
                }
        }
    }
    return isPermissionDenied()
}

private const val HTTP_FORBIDDEN: Int = 403

/**
 * Maps collected worker failures to a [WorkerRunResult]: no failures
 * succeeds, any terminal failure (subscription denial, blob-integrity
 * failure, or user-content entitlement denial) stops terminally instead
 * of retrying forever, and anything else keeps the existing retry behavior.
 */
internal fun List<Throwable>.toWorkerResult(): WorkerRunResult =
    when {
        isEmpty() -> WorkerRunResult.success()
        any { it.isTerminalSyncFailure() } -> WorkerRunResult.failure()
        else -> WorkerRunResult.retry()
    }

/**
 * The failure that represents a collected sync failure list for telemetry:
 * the first terminal failure when present (it decides the terminal
 * mapping in [toWorkerResult]), else the first failure.
 */
internal fun List<Throwable>.primarySyncFailure(): Throwable? = firstOrNull { it.isTerminalSyncFailure() } ?: firstOrNull()

/**
 * Bounded failure context for a collected sync failure list (ENC-842):
 * the [primarySyncFailure] classified by [syncOperationErrorType], or
 * null for an empty list. Shared by the cloud sync workers so the
 * failure-context construction cannot drift between copies.
 */
internal fun List<Throwable>.primaryFailureContext(): WorkerFailureContext? {
    if (isEmpty()) return null
    val primary = primarySyncFailure()
    val errorType = primary.syncOperationErrorType()
    return WorkerFailureContext.forFailureCount(errorType, size, primary)
}

/**
 * Maps a sync failure throwable to the bounded telemetry error type
 * (ENC-842): typed Firebase signals in the causal chain win (subscription
 * denial → auth-not-entitled, unauthenticated, not-found, rate-limited,
 * unavailable/timeout), then the generic telemetry socket/IO mapping
 * covers storage and network signals; anything else is
 * [OperationErrorType.UNKNOWN].
 */
internal fun Throwable?.syncOperationErrorType(): OperationErrorType {
    for (current in causeChain()) {
        typedSyncErrorType(current)?.let { return it }
    }
    return genericOperationErrorType()
}

/** The typed signal carried by [current], or null when it carries none. */
private fun typedSyncErrorType(current: Throwable): OperationErrorType? =
    when (current) {
        is BlobIntegrityException -> OperationErrorType.SHA256_MISMATCH
        is UserContentException -> current.errorType
        is FirebaseFirestoreException -> nameSyncErrorType(current.code.name)
        is FirebaseFunctionsException -> nameSyncErrorType(current.code.name)
        is StorageException -> storageSyncErrorType(current.errorCode)
        else -> null
    }

/**
 * Shared name-based mapping for the Firestore and Functions code enums,
 * which carry identical names for the codes mapped here. Matching on
 * [codeName] keeps one table for both Firebase surfaces.
 */
private fun nameSyncErrorType(codeName: String): OperationErrorType? =
    when (codeName) {
        "PERMISSION_DENIED" -> OperationErrorType.AUTH_NOT_ENTITLED
        "UNAUTHENTICATED" -> OperationErrorType.AUTH_UNAUTHENTICATED
        "NOT_FOUND" -> OperationErrorType.RESOURCE_NOT_FOUND
        "RESOURCE_EXHAUSTED" -> OperationErrorType.RATE_LIMITED
        "UNAVAILABLE" -> OperationErrorType.NETWORK_OFFLINE
        "DEADLINE_EXCEEDED" -> OperationErrorType.NETWORK_TIMEOUT
        else -> null
    }

private fun storageSyncErrorType(errorCode: Int): OperationErrorType? =
    when (errorCode) {
        StorageException.ERROR_NOT_AUTHORIZED -> OperationErrorType.AUTH_NOT_ENTITLED
        StorageException.ERROR_OBJECT_NOT_FOUND -> OperationErrorType.RESOURCE_NOT_FOUND
        StorageException.ERROR_QUOTA_EXCEEDED -> OperationErrorType.RATE_LIMITED
        else -> null
    }

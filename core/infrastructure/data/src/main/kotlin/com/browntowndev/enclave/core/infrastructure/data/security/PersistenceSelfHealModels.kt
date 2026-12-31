package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

enum class PersistenceBoundary {
    ROOM,
    FIRESTORE,
    DATASTORE,
    ENCRYPTED_SHARED_PREFERENCES,
    SHARED_PREFERENCES,
    WORKER,
    EMBEDDING_CONSUMER,
}

enum class SensitiveRepairAction {
    NONE,
    REPAIRED,
    DEFERRED_LOCKED,
    REJECTED_MALFORMED_ENVELOPE,
    REJECTED_INVALID_CIPHERTEXT,
    REJECTED_UNSUPPORTED_FIELD,
}

data class SensitiveFieldRef(
    val owner: String,
    val field: String,
    val boundary: PersistenceBoundary,
    val collectionPath: String? = null,
)

data class SensitiveRepairEvent(
    val ref: SensitiveFieldRef,
    val action: SensitiveRepairAction,
    val entityId: String,
    val sourceSide: String,
)

data class SensitiveRepairResult(
    val value: String?,
    val action: SensitiveRepairAction,
    val event: SensitiveRepairEvent? = null,
)

class SensitivePersistenceLockedException(
    message: String,
) : IllegalStateException(message)

/** Fail-closed sync-boundary failure (ENC-1387): the doc's sensitive fields did not apply. */
class SensitiveBoundaryException(
    message: String,
    cause: Throwable? = null,
    /** Bounded error code only (server per-item code or local class code); never payload data. */
    val errorCode: String = "boundary_failure",
    val collectionPath: String? = null,
    /** Server (camelCase) field name when the failure is field-scoped. */
    val field: String? = null,
) : IllegalStateException(message, cause) {
    /** Bounded telemetry message: collection, field, and error code only — never entityId or values. */
    fun boundedMessage(): String =
        "sensitive_boundary;collection=${collectionPath.orEmpty()};field=${field.orEmpty()};error=$errorCode"

    /** Bounded [OperationErrorType] derived only from [errorCode]. */
    fun errorType(): OperationErrorType = sensitiveBoundaryErrorType(errorCode)
}

/** Maps a bounded sensitive-boundary error code onto an EXPECTED [OperationErrorType]. */
fun sensitiveBoundaryErrorType(errorCode: String): OperationErrorType =
    when {
        errorCode == "not_found" -> OperationErrorType.RESOURCE_NOT_FOUND
        errorCode == "store_failed" || errorCode == "encrypt_failed" -> OperationErrorType.TRANSIENT_RETRY
        else -> OperationErrorType.VALIDATION_FAILED
    }

/** Keeps a server/local error string inside the bounded `[a-z0-9_]` code alphabet. */
fun boundedErrorCode(raw: String?): String {
    val cleaned = raw?.lowercase()?.filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.orEmpty()
    return cleaned.ifEmpty { "server_error" }
}

/**
 * Queued when [SensitivePersistenceSelfHealer.decryptForRead] repairs plaintext at rest while the
 * vault is unlocked. [SensitiveRoomReadRepairApplier] persists [encryptedValue] back to Room.
 */
data class SensitiveRoomReadRepair(
    val ref: SensitiveFieldRef,
    val entityId: String,
    val encryptedValue: String,
    val markForSync: Boolean = true,
)

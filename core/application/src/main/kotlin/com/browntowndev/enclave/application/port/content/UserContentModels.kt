package com.browntowndev.enclave.application.port.content

import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import java.io.IOException

/** Decoded-byte cap per chunked-blob chunk; mirrors the server cap (ENC-1385). */
const val USER_CONTENT_CHUNK_BYTES: Int = 262_144

/** Server-side field collections address one stored field by this target. */
data class UserContentTarget(
    val collection: String,
    val entityId: String,
    val field: String = DEFAULT_FIELD,
) {
    companion object {
        const val DEFAULT_FIELD: String = "body"
    }
}

data class UserContentEncryptItem(
    val target: UserContentTarget,
    val plaintext: String,
)

data class UserContentEncryptResult(
    val target: UserContentTarget,
    val contentHashSha3Hex: String,
)

/**
 * One batch encrypt result in request order. [error] carries the server
 * per-item error code verbatim (ENC-1385 client contract) and is null on success.
 */
data class UserContentBatchEncryptResult(
    val collection: String,
    val entityId: String,
    val field: String,
    val ok: Boolean,
    val contentHashSha3Hex: String? = null,
    val error: String? = null,
)

/** One batch decrypt result in request order; [error] mirrors the server code verbatim. */
data class UserContentBatchDecryptResult(
    val collection: String,
    val entityId: String,
    val field: String,
    val ok: Boolean,
    val plaintext: String? = null,
    val error: String? = null,
)

/** One sealed chunk: server envelope plus its SHA-3 content hash. */
data class UserContentEncryptedChunk(
    val entityId: String,
    val index: Int,
    val envelope: String,
    val chunkHashSha3Hex: String,
)

/** Outcome of [UserContentPort.enroll]; failures stay values so startup can fail open. */
sealed interface UserContentEnrollResult {
    data class Enrolled(
        val created: Boolean?,
    ) : UserContentEnrollResult

    data object NotSignedIn : UserContentEnrollResult

    data class Failed(
        val errorType: OperationErrorType,
        val httpStatus: Int?,
    ) : UserContentEnrollResult
}

/**
 * Transport-level failure for content calls (missing endpoint, HTTP error, or
 * malformed response). Per-item batch errors never surface through this type.
 */
class UserContentException(
    val errorType: OperationErrorType,
    override val message: String,
    cause: Throwable? = null,
    val httpStatus: Int? = null,
) : IOException(message, cause)

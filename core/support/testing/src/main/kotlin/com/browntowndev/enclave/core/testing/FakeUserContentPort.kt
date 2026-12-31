package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.content.UserContentBatchDecryptResult
import com.browntowndev.enclave.application.port.content.UserContentBatchEncryptResult
import com.browntowndev.enclave.application.port.content.UserContentEncryptItem
import com.browntowndev.enclave.application.port.content.UserContentEncryptResult
import com.browntowndev.enclave.application.port.content.UserContentEnrollResult
import com.browntowndev.enclave.application.port.content.UserContentEncryptedChunk
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.UserContentTarget
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.sha256Hex
import kotlinx.coroutines.delay

/** In-memory [UserContentPort] fake (ENC-1386); stores fields and chunks by target/envelope. */
class FakeUserContentPort : UserContentPort {
    var enrollResult: UserContentEnrollResult = UserContentEnrollResult.Enrolled(created = true)
    var enrollException: Throwable? = null
    var enrollCallCount = 0

    /** Enroll results consumed in order before [enrollResult] applies. */
    val enrollResultQueue = ArrayDeque<UserContentEnrollResult>()

    /** Enroll exceptions consumed in order before [enrollException] applies. */
    val enrollExceptionQueue = ArrayDeque<Throwable>()

    /** When true, enroll suspends until the caller cancels. */
    var enrollSuspendsUntilCancelled = false

    val plaintextByTarget = mutableMapOf<UserContentTarget, String>()
    private val bytesByEnvelope = mutableMapOf<String, ByteArray>()

    override suspend fun enroll(): UserContentEnrollResult {
        enrollCallCount += 1
        if (enrollSuspendsUntilCancelled) delay(Long.MAX_VALUE)
        if (enrollExceptionQueue.isNotEmpty()) throw enrollExceptionQueue.removeFirst()
        enrollException?.let { throw it }
        if (enrollResultQueue.isNotEmpty()) return enrollResultQueue.removeFirst()
        return enrollResult
    }

    override suspend fun encryptField(
        target: UserContentTarget,
        plaintext: String,
    ): UserContentEncryptResult {
        plaintextByTarget[target] = plaintext
        return UserContentEncryptResult(target, contentHashSha3Hex = plaintext.sha256Hex())
    }

    override suspend fun decryptField(target: UserContentTarget): String =
        plaintextByTarget[target]
            ?: throw UserContentException(
                errorType = OperationErrorType.fromHttpStatus(HTTP_NOT_FOUND),
                message = "User content not found.",
                httpStatus = HTTP_NOT_FOUND,
            )

    override suspend fun encryptBatch(items: List<UserContentEncryptItem>): List<UserContentBatchEncryptResult> {
        if (items.isEmpty()) return emptyList()
        return items.map { item ->
            if (item.plaintext.isEmpty()) {
                UserContentBatchEncryptResult(
                    collection = item.target.collection,
                    entityId = item.target.entityId,
                    field = item.target.field,
                    ok = false,
                    error = "invalid_plaintext",
                )
            } else {
                encryptField(item.target, item.plaintext)
                UserContentBatchEncryptResult(
                    collection = item.target.collection,
                    entityId = item.target.entityId,
                    field = item.target.field,
                    ok = true,
                    contentHashSha3Hex = item.plaintext.sha256Hex(),
                )
            }
        }
    }

    override suspend fun decryptBatch(targets: List<UserContentTarget>): List<UserContentBatchDecryptResult> =
        targets.map { target ->
            val plaintext = plaintextByTarget[target]
            if (plaintext == null) {
                UserContentBatchDecryptResult(
                    collection = target.collection,
                    entityId = target.entityId,
                    field = target.field,
                    ok = false,
                    error = "not_found",
                )
            } else {
                UserContentBatchDecryptResult(
                    collection = target.collection,
                    entityId = target.entityId,
                    field = target.field,
                    ok = true,
                    plaintext = plaintext,
                )
            }
        }

    override suspend fun encryptChunk(
        entityId: String,
        index: Int,
        bytes: ByteArray,
    ): UserContentEncryptedChunk {
        val envelope = "PCENC:v2:kms:fake:$entityId:$index:${bytes.sha256Hex()}"
        bytesByEnvelope[envelope] = bytes.copyOf()
        return UserContentEncryptedChunk(entityId, index, envelope, chunkHashSha3Hex = bytes.sha256Hex())
    }

    override suspend fun decryptChunk(
        entityId: String,
        index: Int,
        envelope: String,
    ): ByteArray =
        bytesByEnvelope[envelope]?.copyOf()
            ?: throw UserContentException(
                errorType = OperationErrorType.fromHttpStatus(HTTP_BAD_REQUEST),
                message = "User content chunk decryption failed.",
                httpStatus = HTTP_BAD_REQUEST,
            )

    private companion object {
        const val HTTP_NOT_FOUND: Int = 404
        const val HTTP_BAD_REQUEST: Int = 400
    }
}

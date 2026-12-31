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
import com.browntowndev.enclave.domain.util.toLowercaseHex
import kotlinx.coroutines.delay
import java.security.MessageDigest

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

    /** Mirrors the server per-item plaintext cap (contentFunctions MAX_PLAINTEXT_CHARS). */
    var maxPlaintextChars: Int = MAX_PLAINTEXT_CHARS

    /** When set, batch encrypt/decrypt throw it (transient-failure knob). */
    var encryptBatchFailure: Throwable? = null
    var decryptBatchFailure: Throwable? = null

    var encryptCallCount = 0
    var decryptCallCount = 0

    /** Targets of every decryptBatch call, in call order (ENC-1393 skip assertions). */
    val decryptBatchCallTargets = mutableListOf<List<UserContentTarget>>()

    /** Clears recorded batch call counts and targets. */
    fun clearCallRecords() {
        encryptCallCount = 0
        decryptCallCount = 0
        decryptBatchCallTargets.clear()
    }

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
        encryptCallCount += 1
        if (plaintext.length > maxPlaintextChars) {
            throw UserContentException(
                errorType = OperationErrorType.fromHttpStatus(HTTP_BAD_REQUEST),
                message = "User content plaintext too large.",
                httpStatus = HTTP_BAD_REQUEST,
            )
        }
        plaintextByTarget[target] = plaintext
        return UserContentEncryptResult(target, contentHashSha3Hex = plaintext.sha3Hex())
    }

    override suspend fun decryptField(target: UserContentTarget): String =
        plaintextByTarget[target]
            ?: throw UserContentException(
                errorType = OperationErrorType.fromHttpStatus(HTTP_NOT_FOUND),
                message = "User content not found.",
                httpStatus = HTTP_NOT_FOUND,
            )

    override suspend fun encryptBatch(items: List<UserContentEncryptItem>): List<UserContentBatchEncryptResult> {
        encryptCallCount += 1
        encryptBatchFailure?.let { throw it }
        if (items.isEmpty()) return emptyList()
        return items.map { item ->
            if (item.plaintext.length > maxPlaintextChars) {
                UserContentBatchEncryptResult(
                    collection = item.target.collection,
                    entityId = item.target.entityId,
                    field = item.target.field,
                    ok = false,
                    error = "plaintext_too_large",
                )
            } else if (item.plaintext.isEmpty()) {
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
                    contentHashSha3Hex = item.plaintext.sha3Hex(),
                )
            }
        }
    }

    override suspend fun decryptBatch(targets: List<UserContentTarget>): List<UserContentBatchDecryptResult> {
        decryptCallCount += 1
        decryptBatchCallTargets += targets.toList()
        decryptBatchFailure?.let { throw it }
        return targets.map { target ->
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

    /** SHA3-256 hex of this string's UTF-8 bytes, matching the server content hash. */
    private fun String.sha3Hex(): String =
        MessageDigest.getInstance("SHA3-256").digest(toByteArray(Charsets.UTF_8)).toLowercaseHex()

    private companion object {
        const val HTTP_NOT_FOUND: Int = 404
        const val HTTP_BAD_REQUEST: Int = 400
        const val MAX_PLAINTEXT_CHARS: Int = 524_288
    }
}

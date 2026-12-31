package com.browntowndev.enclave.application.port.content

/**
 * User-content encryption over the deployed content functions (ENC-1362/1385):
 * enroll, single-field and batch field encrypt/decrypt, and chunked blob
 * transfer. Implementations own the HTTP transport; callers pass targets and
 * plain values only.
 *
 * Field decrypt is a straight server call addressed by target: the server
 * reads the envelope it stored for the target, so decrypt takes no envelope
 * and keeps no cache. Chunk decrypts take the caller-held envelope.
 */
interface UserContentPort {
    /** Idempotent enroll. Never throws for transport failures; see [UserContentEnrollResult]. */
    suspend fun enroll(): UserContentEnrollResult

    suspend fun encryptField(
        target: UserContentTarget,
        plaintext: String,
    ): UserContentEncryptResult

    suspend fun decryptField(target: UserContentTarget): String

    /**
     * Per-item results in request order; per-item errors never throw the whole batch.
     *
     * Empty input returns an empty list. Any size is accepted: implementations
     * chunk requests (at most 100 items, and at most 1,000,000 total plaintext
     * chars for encrypt) and concatenate the per-request results. An item over
     * the server per-item plaintext cap still goes in its own request; the
     * server answers with a per-item error such as `invalid_plaintext` or
     * `batch_too_large`, which surfaces on that item's result.
     */
    suspend fun encryptBatch(items: List<UserContentEncryptItem>): List<UserContentBatchEncryptResult>

    /**
     * Per-item results in request order; per-item errors never throw the whole batch.
     *
     * Empty input returns an empty list. Any size is accepted: implementations
     * chunk requests (at most 100 items) and concatenate the per-request
     * results. Per-item server codes such as `not_found` or `batch_too_large`
     * may appear on individual results.
     */
    suspend fun decryptBatch(targets: List<UserContentTarget>): List<UserContentBatchDecryptResult>

    suspend fun encryptChunk(
        entityId: String,
        index: Int,
        bytes: ByteArray,
    ): UserContentEncryptedChunk

    /**
     * Decrypts one chunk. A null or empty [envelope] selects stored mode:
     * the server decrypts the envelope it retained for (`entityId`, `index`)
     * at encrypt time (ENC-1388), so callers need not hold envelopes. A
     * non-empty [envelope] decrypts the caller-held envelope (back-compat).
     */
    suspend fun decryptChunk(
        entityId: String,
        index: Int,
        envelope: String? = null,
    ): ByteArray

    /** Splits [bytes] into [USER_CONTENT_CHUNK_BYTES] parts and encrypts each in order. */
    suspend fun encryptBlobChunks(
        entityId: String,
        bytes: ByteArray,
    ): List<UserContentEncryptedChunk> {
        if (bytes.isEmpty()) return emptyList()
        val chunks = mutableListOf<UserContentEncryptedChunk>()
        var index = 0
        var offset = 0
        while (offset < bytes.size) {
            val endExclusive = minOf(offset + USER_CONTENT_CHUNK_BYTES, bytes.size)
            chunks += encryptChunk(entityId, index, bytes.copyOfRange(offset, endExclusive))
            offset = endExclusive
            index += 1
        }
        return chunks
    }

    /** Decrypts [envelopes] in index order and concatenates the decoded bytes. */
    suspend fun decryptBlobChunks(
        entityId: String,
        envelopes: List<String>,
    ): ByteArray {
        val parts = envelopes.mapIndexed { index, envelope -> decryptChunk(entityId, index, envelope) }
        val joined = ByteArray(parts.sumOf { it.size })
        var offset = 0
        for (part in parts) {
            part.copyInto(joined, destinationOffset = offset)
            offset += part.size
        }
        return joined
    }
}

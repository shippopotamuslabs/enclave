package com.browntowndev.enclave.application.port.content

/**
 * Encrypts [bytes] as chunks under [entityId] and builds the v2 manifest.
 * Throws [BlobIntegrityException] when SHA3-256 is unavailable, because a
 * manifest without the full-blob hash could never verify on download, and
 * when the estimated (or actual) encoded manifest would exceed
 * [BLOB_MANIFEST_MAX_ENCODED_CHARS] — the size guard runs BEFORE any chunk
 * encrypt call, so an oversize blob seals nothing. Mid-upload chunk
 * failures propagate from the port before any manifest exists, so the
 * caller records no completion and the entity stays retriable. Empty input
 * produces a zero-chunk manifest (port semantics).
 */
suspend fun UserContentPort.encryptBlobToManifest(
    entityId: String,
    bytes: ByteArray,
    sha3: (ByteArray) -> String? = ::blobSha3Hex,
): BlobManifest {
    requireEstimatedManifestFits(entityId, bytes.size.toLong())
    val fullSha = sha3(bytes) ?: throw BlobIntegrityException("SHA3-256 unavailable; cannot form blob manifest")
    val encrypted = encryptBlobChunks(entityId, bytes)
    val manifest =
        BlobManifest(
            entityId = entityId,
            totalSizeBytes = bytes.size.toLong(),
            sha3Hex = fullSha,
            chunks = encrypted.toChunkRefs(entityId),
        )
    requireEncodedManifestFits(manifest)
    return manifest
}

private fun requireEstimatedManifestFits(
    entityId: String,
    totalSizeBytes: Long,
) {
    val estimated = estimateBlobManifestEncodedLength(entityId, totalSizeBytes)
    if (estimated > BLOB_MANIFEST_MAX_ENCODED_CHARS) {
        throw BlobIntegrityException(
            "Blob manifest too large for $entityId: estimated $estimated chars exceeds $BLOB_MANIFEST_MAX_ENCODED_CHARS",
        )
    }
}

private fun requireEncodedManifestFits(manifest: BlobManifest) {
    if (manifest.encode().length > BLOB_MANIFEST_MAX_ENCODED_CHARS) {
        throw BlobIntegrityException("Encoded blob manifest too large for ${manifest.entityId}")
    }
}

private fun List<UserContentEncryptedChunk>.toChunkRefs(entityId: String): List<BlobChunkRef> =
    mapIndexed { position, chunk ->
        if (chunk.index != position) {
            throw BlobIntegrityException("Chunk index mismatch for $entityId: ${chunk.index} != $position")
        }
        BlobChunkRef(index = chunk.index, chunkHashSha3Hex = chunk.chunkHashSha3Hex)
    }

/**
 * Decrypts [manifest] chunks in index order (stored mode: the server
 * decrypts the envelope retained at encrypt time for each
 * (entityId, index)) and verifies integrity BEFORE the caller writes any
 * local cache: total size, per-chunk SHA3 where the manifest carries a
 * hash, and the full-blob SHA3-256. Verification unavailable (null from
 * [sha3]) fails closed as a mismatch. Any failure throws
 * [BlobIntegrityException] (decrypt transport failures propagate from the
 * port); no bytes are returned in either case.
 */
suspend fun UserContentPort.downloadVerifiedBlob(
    manifest: BlobManifest,
    sha3: (ByteArray) -> String? = ::blobSha3Hex,
): ByteArray {
    shaOrThrow(ByteArray(0), sha3)
    val ordered = manifest.chunks.sortedBy { it.index }
    if (ordered.map { it.index } != ordered.indices.toList()) {
        throw BlobIntegrityException("Blob manifest chunk indexes are not contiguous from 0")
    }
    val parts = ordered.map { chunk -> decryptVerifiedChunk(manifest, chunk, sha3) }
    val assembled = ByteArray(parts.sumOf { it.size })
    var offset = 0
    for (part in parts) {
        part.copyInto(assembled, destinationOffset = offset)
        offset += part.size
    }
    verifyAssembled(manifest, assembled, sha3)
    return assembled
}

private suspend fun UserContentPort.decryptVerifiedChunk(
    manifest: BlobManifest,
    chunk: BlobChunkRef,
    sha3: (ByteArray) -> String?,
): ByteArray {
    val plain = decryptChunk(manifest.entityId, chunk.index)
    if (chunk.chunkHashSha3Hex.isNotEmpty() && !shaOrThrow(plain, sha3).equals(chunk.chunkHashSha3Hex, ignoreCase = true)) {
        throw BlobIntegrityException("Chunk ${chunk.index} hash mismatch for ${manifest.entityId}")
    }
    return plain
}

private fun verifyAssembled(
    manifest: BlobManifest,
    assembled: ByteArray,
    sha3: (ByteArray) -> String?,
) {
    if (assembled.size.toLong() != manifest.totalSizeBytes) {
        throw BlobIntegrityException(
            "Blob size mismatch for ${manifest.entityId}: ${assembled.size} != ${manifest.totalSizeBytes}",
        )
    }
    if (!shaOrThrow(assembled, sha3).equals(manifest.sha3Hex, ignoreCase = true)) {
        throw BlobIntegrityException("Blob SHA3-256 mismatch for ${manifest.entityId}")
    }
}

/** SHA3-256 of [bytes], failing closed when the algorithm is unavailable (see [blobSha3Hex]). */
private fun shaOrThrow(
    bytes: ByteArray,
    sha3: (ByteArray) -> String?,
): String =
    sha3(bytes)
        ?: throw BlobIntegrityException("SHA3-256 unavailable; blob verification cannot run, failing closed")

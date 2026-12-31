package com.browntowndev.enclave.application.port.content

import com.browntowndev.enclave.domain.util.toLowercaseHex
import java.security.MessageDigest

/**
 * Chunked-blob manifest (ENC-1388): the sync record that replaces a Firebase
 * Storage download URL in the existing `remote_url` / `remote_preview_url`
 * metadata slots when a blob moves to the chunked user-content endpoints
 * (ENC-1385/1386). No Room schema change: the manifest string lives in the
 * same text column the legacy storage URL occupied, so it rides the existing
 * Firestore metadata sync to other devices exactly as the URL did.
 *
 * Format v2: `blobmanifest:v2|<entityId>|<totalSize>|<sha3Hex>|<chunkCount>`
 * followed by one `|<chunkHashSha3Hex>` part per chunk in index order.
 * Envelopes are NOT carried (v1 did, and a full-size chunk envelope alone
 * nearly fills the 512 Ki-char server field cap, so only ~1chunk fits):
 * the server retains each sealed chunk at encrypt time and decrypts by
 * index in stored mode. The `|` separator is safe because every field is
 * either digits, hex, or the server entity-id alphabet.
 */
const val BLOB_MANIFEST_PREFIX: String = "blobmanifest:v2"

/** Any-version manifest detection prefix; unknown versions fail closed at decode. */
const val BLOB_MANIFEST_ANY_PREFIX: String = "blobmanifest:"

/**
 * Encoded manifest ceiling, mirroring the server single-field plaintext cap
 * (`MAX_PLAINTEXT_CHARS` in contentFunctions.ts): the manifest rides the
 * encrypted metadata field, so it must fit that cap.
 */
const val BLOB_MANIFEST_MAX_ENCODED_CHARS: Int = 524_288

/** Hex chars in a SHA3-256 digest. */
const val SHA3_HEX_CHARS: Int = 64

/** Deterministic chunk entity ids, namespaced by kind so a library blob, a
 * library preview, and a message file can never collide in the server
 * `blobs` collection. The server accepts `[A-Za-z0-9_-]` ids only, hence
 * dash separators; entity ids in this codebase are UUIDs. */
fun libraryBlobEntityId(itemId: String): String = "library-blob-$itemId"

fun libraryPreviewEntityId(itemId: String): String = "library-preview-$itemId"

fun messageFileEntityId(fileId: String): String = "message-file-$fileId"

/**
 * Estimated encoded manifest length for a blob of [totalSizeBytes] under
 * [entityId]: header (`prefix|entityId|totalSize|sha3|chunkCount`) plus one
 * `|<chunkHash>` segment per chunk, assuming the full 64-char hash per chunk.
 * Exact when every chunk hash is 64 chars (the server always returns one);
 * chunks with an empty hash encode shorter, so the estimate never
 * undercounts a real manifest.
 */
fun estimateBlobManifestEncodedLength(
    entityId: String,
    totalSizeBytes: Long,
): Long {
    val chunkCount =
        if (totalSizeBytes <= 0L) {
            0L
        } else {
            (totalSizeBytes + USER_CONTENT_CHUNK_BYTES - 1L) / USER_CONTENT_CHUNK_BYTES
        }
    val sha3HexChars = SHA3_HEX_CHARS.toLong()
    return BLOB_MANIFEST_PREFIX.length.toLong() +
        1 + entityId.length +
        1 + totalSizeBytes.toString().length +
        1 + sha3HexChars +
        1 + chunkCount.toString().length +
        chunkCount * (1 + sha3HexChars)
}

/** One chunk inside a [BlobManifest]: its position and per-chunk SHA3-256 hash. */
data class BlobChunkRef(
    val index: Int,
    val chunkHashSha3Hex: String,
)

/**
 * Manifest for one chunked blob: chunk entity id, total plaintext size,
 * SHA3-256 hex of the full plaintext, and the per-chunk hash refs in index
 * order. The sealed envelopes live server-side (stored mode, ENC-1388).
 * An empty blob has zero chunks and the SHA3-256 of empty input; the chunk
 * port helper encrypts nothing for it.
 */
data class BlobManifest(
    val entityId: String,
    val totalSizeBytes: Long,
    val sha3Hex: String,
    val chunks: List<BlobChunkRef>,
) {
    fun encode(): String {
        val out = StringBuilder(BLOB_MANIFEST_PREFIX)
        out.append('|').append(entityId)
        out.append('|').append(totalSizeBytes)
        out.append('|').append(sha3Hex)
        out.append('|').append(chunks.size)
        for (chunk in chunks) {
            out.append('|').append(chunk.chunkHashSha3Hex)
        }
        return out.toString()
    }
}

/** True when [value] carries any manifest prefix (vs a legacy storage URL). */
fun isBlobManifest(value: String?): Boolean = value?.startsWith(BLOB_MANIFEST_ANY_PREFIX) == true

/**
 * Parses a v2 manifest produced by [BlobManifest.encode]. Returns null for
 * any non-manifest, v1, unknown-version, or malformed value; callers that
 * see the prefix must treat null as fail-closed, never as a legacy fallback.
 */
fun decodeBlobManifest(value: String?): BlobManifest? {
    if (value == null || !value.startsWith(BLOB_MANIFEST_PREFIX)) return null
    val parts = value.split('|')
    val header = parseManifestHeader(parts) ?: return null
    val chunks = (0 until header.chunkCount).mapNotNull { index -> parseChunkRef(parts[5 + index], index) }
    if (chunks.size != header.chunkCount) return null
    return BlobManifest(header.entityId, header.totalSizeBytes, header.sha3Hex, chunks)
}

private data class ManifestHeader(val entityId: String, val totalSizeBytes: Long, val sha3Hex: String, val chunkCount: Int)

private fun parseManifestHeader(parts: List<String>): ManifestHeader? {
    if (parts.size < 5 || parts[0] != BLOB_MANIFEST_PREFIX) return null
    val count = parts[4].toIntOrNull()?.takeIf { it >= 0 }
    val entityId = parts[1].takeIf { ENTITY_ID_REGEX.matches(it) }
    val totalSize = parts[2].toLongOrNull()?.takeIf { it >= 0 }
    val sha3 = parts[3].takeIf { SHA3_HEX_REGEX.matches(it) }?.lowercase()
    if (count == null || entityId == null) return null
    if (totalSize == null || sha3 == null) return null
    if (parts.size != 5 + count) return null
    return ManifestHeader(entityId, totalSize, sha3, count)
}

private fun parseChunkRef(part: String, index: Int): BlobChunkRef? {
    if (part.isNotEmpty() && !SHA3_HEX_REGEX.matches(part)) return null
    return BlobChunkRef(index = index, chunkHashSha3Hex = part.lowercase())
}

private val ENTITY_ID_REGEX = Regex("[A-Za-z0-9_-]{1,128}")
private val SHA3_HEX_REGEX = Regex("[0-9a-fA-F]{64}")

/**
 * Lowercase hex SHA3-256 of [bytes], or null when the algorithm is
 * unavailable on this device (ENC-1393 semantics: no substitute hash).
 * Callers must fail closed on null: chunk AAD binds (uid, blobs,
 * chunk:{index}, entityId) but carries no blob version, so without the
 * full-blob hash a same-index chunk from another blob version would
 * decrypt and swap in cleanly (ENC-1388).
 */
fun blobSha3Hex(bytes: ByteArray): String? =
    runCatching { MessageDigest.getInstance("SHA3-256").digest(bytes).toLowercaseHex() }.getOrNull()

/** Integrity failure for chunked blobs: malformed manifest, hash mismatch, or unavailable verification. */
class BlobIntegrityException(message: String) : Exception(message)

/**
 * The remote slot still holds pre-conversion legacy state (a Storage URL or
 * absent manifest), so no chunked download can run yet (ENC-1389). This is
 * not tampering: retrying after the startup rewrite converts the entity
 * can succeed, so sync classification keeps this type non-terminal,
 * unlike [BlobIntegrityException].
 */
class LegacyBlobNotConvertedException(message: String) : Exception(message)

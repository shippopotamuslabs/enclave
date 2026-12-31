package com.browntowndev.enclave.application.port.content

import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.MessageDigest

class BlobManifestTest {
    private val userContent = FakeUserContentPort()

    @Test
    fun `entity id derivations are namespaced by kind and server-safe`() {
        assertEquals("library-blob-item-1", libraryBlobEntityId("item-1"))
        assertEquals("library-preview-item-1", libraryPreviewEntityId("item-1"))
        assertEquals("message-file-file-1", messageFileEntityId("file-1"))
        assertTrue(Regex("[A-Za-z0-9_-]{1,128}").matches(libraryBlobEntityId("item-1")))
        assertTrue(Regex("[A-Za-z0-9_-]{1,128}").matches(libraryPreviewEntityId("item-1")))
        assertTrue(Regex("[A-Za-z0-9_-]{1,128}").matches(messageFileEntityId("file-1")))
    }

    @Test
    fun `encode and decode round-trip hashes size and sha3`() =
        runTest {
            val bytes = ByteArray(USER_CONTENT_CHUNK_BYTES + 3) { (it % 97).toByte() }
            val manifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-1"), bytes)

            val decoded = decodeBlobManifest(manifest.encode())

            assertEquals(manifest, decoded)
            assertTrue(isBlobManifest(manifest.encode()))
            assertFalse(isBlobManifest("https://storage.test/users/uid-1/library/doc-1"))
            assertFalse(isBlobManifest(null))
        }

    @Test
    fun `empty blob manifest has zero chunks and the empty-input sha3`() =
        runTest {
            val manifest = userContent.encryptBlobToManifest(messageFileEntityId("f-1"), ByteArray(0))

            assertEquals(0L, manifest.totalSizeBytes)
            assertTrue(manifest.chunks.isEmpty())
            assertEquals(
                MessageDigest.getInstance("SHA3-256").digest(ByteArray(0)).joinToString("") { "%02x".format(it) },
                manifest.sha3Hex,
            )
            assertEquals(manifest, decodeBlobManifest(manifest.encode()))
            assertArrayEquals(ByteArray(0), userContent.downloadVerifiedBlob(manifest))
        }

    @Test
    fun `decode rejects malformed manifests`() {
        assertNull(decodeBlobManifest(null))
        assertNull(decodeBlobManifest("https://storage.test/x"))
        assertNull(decodeBlobManifest("blobmanifest:v2|"))
        assertNull(decodeBlobManifest("blobmanifest:v2|bad:id|1|${"a".repeat(64)}|0"))
        assertNull(decodeBlobManifest("blobmanifest:v2|ent-1|-1|${"a".repeat(64)}|0"))
        assertNull(decodeBlobManifest("blobmanifest:v2|ent-1|1|nothex|0"))
        assertNull(decodeBlobManifest("blobmanifest:v2|ent-1|1|${"a".repeat(64)}|1"))
        assertNull(decodeBlobManifest("blobmanifest:v2|ent-1|1|${"a".repeat(64)}|0|extra"))
        assertNull(decodeBlobManifest("blobmanifest:v2|ent-1|1|${"a".repeat(64)}|1|not-a-hash"))
        // Prefix detection still fires so callers fail closed instead of legacy fallback.
        assertTrue(isBlobManifest("blobmanifest:v2|garbage"))
    }

    @Test
    fun `v1 and unknown-version manifests are detected but fail closed at decode`() {
        val hash = "a".repeat(64)
        val v1 = "blobmanifest:v1|library-blob-doc-1|3|$hash|1|UE9FTkMn$hash"
        assertTrue(isBlobManifest(v1))
        assertNull(decodeBlobManifest(v1))
        assertTrue(isBlobManifest("blobmanifest:v9|garbage"))
        assertNull(decodeBlobManifest("blobmanifest:v9|garbage"))
        assertNull(decodeBlobManifest("blobmanifest:v1|"))
    }

    @Test
    fun `manifest v2 carries no envelopes and stored-mode download round-trips`() =
        runTest {
            val bytes = ByteArray(USER_CONTENT_CHUNK_BYTES + 5) { (it % 89).toByte() }
            val manifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-9"), bytes)

            val encoded = manifest.encode()
            assertTrue(encoded.startsWith("blobmanifest:v2|"))
            assertFalse(encoded.contains("PCENC"))

            val restored = userContent.downloadVerifiedBlob(decodeBlobManifest(encoded)!!)
            assertArrayEquals(bytes, restored)
        }

    @Test
    fun `fake rejects a supplied envelope presented at the wrong index`() =
        runTest {
            val entityId = libraryBlobEntityId("doc-swap")
            val chunks = userContent.encryptBlobChunks(entityId, ByteArray(USER_CONTENT_CHUNK_BYTES + 1) { 0x62 })

            val swapped = suspendRunCatching { userContent.decryptChunk(entityId, 0, chunks[1].envelope) }.exceptionOrNull()
            assertTrue(swapped is UserContentException)

            // Stored mode still decrypts each index by lookup.
            assertEquals(USER_CONTENT_CHUNK_BYTES, userContent.decryptChunk(entityId, 0).size)
            assertEquals(1, userContent.decryptChunk(entityId, 1).size)
        }

    @Test
    fun `fake stored-mode decrypt of a missing chunk fails as not found`() =
        runTest {
            val failure = suspendRunCatching { userContent.decryptChunk("library-blob-ghost", 0) }.exceptionOrNull()
            assertTrue(failure is UserContentException)
            assertEquals(404, (failure as UserContentException).httpStatus)
        }

    @Test
    fun `estimator matches the exact encoded length at and around the cap`() {
        // One full chunk, 64-char hash: tune entityId length so the estimate
        // lands exactly on the cap, then one char under and over.
        val size = USER_CONTENT_CHUNK_BYTES.toLong()
        val atCapEntity = "e".repeat(
            (BLOB_MANIFEST_MAX_ENCODED_CHARS - estimateBlobManifestEncodedLength("", size)).toInt(),
        )
        assertEquals(BLOB_MANIFEST_MAX_ENCODED_CHARS.toLong(), estimateBlobManifestEncodedLength(atCapEntity, size))
        assertEquals(
            BLOB_MANIFEST_MAX_ENCODED_CHARS - 1L,
            estimateBlobManifestEncodedLength(atCapEntity.dropLast(1), size),
        )
        assertEquals(
            BLOB_MANIFEST_MAX_ENCODED_CHARS + 1L,
            estimateBlobManifestEncodedLength(atCapEntity + "e", size),
        )
        // Empty blob: header only, no chunk segments.
        assertEquals(
            estimateBlobManifestEncodedLength("ent-1", 0),
            "blobmanifest:v2|ent-1|0|${"a".repeat(64)}|0".length.toLong(),
        )
    }

    @Test
    fun `estimator for a real manifest equals its encoded length`() =
        runTest {
            val bytes = ByteArray(USER_CONTENT_CHUNK_BYTES * 2 + 7) { 0x64 }
            val manifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-est"), bytes)
            assertEquals(
                estimateBlobManifestEncodedLength(manifest.entityId, manifest.totalSizeBytes),
                manifest.encode().length.toLong(),
            )
        }

    @Test
    fun `encryptBlobToManifest refuses an oversize manifest before sealing any chunk`() =
        runTest {
            // A long entity id pushes the estimate over the cap with tiny
            // bytes; the guard must fire before any encryptChunk call.
            val hugeEntityId = "x".repeat(BLOB_MANIFEST_MAX_ENCODED_CHARS)
            val failure =
                suspendRunCatching { userContent.encryptBlobToManifest(hugeEntityId, byteArrayOf(1)) }.exceptionOrNull()
            assertTrue(failure is BlobIntegrityException)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
        }

    @Test
    fun `downloadVerifiedBlob returns the original bytes for a clean manifest`() =
        runTest {
            val bytes = "round trip me".toByteArray()
            val manifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-2"), bytes)

            val restored = userContent.downloadVerifiedBlob(decodeBlobManifest(manifest.encode())!!)

            assertArrayEquals(bytes, restored)
        }

    @Test
    fun `downloadVerifiedBlob fails closed when SHA3-256 is unavailable`() =
        runTest {
            val bytes = "needs verification".toByteArray()
            val manifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-3"), bytes)

            val failure = suspendRunCatching { userContent.downloadVerifiedBlob(manifest, sha3 = { null }) }.exceptionOrNull()
            assertTrue(failure is BlobIntegrityException)
            assertTrue(userContent.decryptChunkCalls.isEmpty())
        }

    @Test
    fun `encryptBlobToManifest fails closed when SHA3-256 is unavailable so no manifest forms`() =
        runTest {
            val failure =
                suspendRunCatching {
                    userContent.encryptBlobToManifest(
                        libraryBlobEntityId("doc-4"),
                        "bytes".toByteArray(),
                        sha3 = { null },
                    )
                }.exceptionOrNull()
            assertTrue(failure is BlobIntegrityException)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
        }

    @Test
    fun `downloadVerifiedBlob rejects non-contiguous chunk indexes`() =
        runTest {
            val manifest =
                BlobManifest(
                    entityId = "library-blob-doc-5",
                    totalSizeBytes = 1,
                    sha3Hex = "a".repeat(64),
                    chunks = listOf(BlobChunkRef(index = 7, chunkHashSha3Hex = "")),
                )

            val failure = suspendRunCatching { userContent.downloadVerifiedBlob(manifest) }.exceptionOrNull()
            assertTrue(failure is BlobIntegrityException)
        }
}

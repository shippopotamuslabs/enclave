@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface, which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.application.port.content.LEGACY_REWRITE_DOC_OPERATION
import com.browntowndev.enclave.application.port.content.UserContentTarget
import com.browntowndev.enclave.core.infrastructure.data.remote.FIRESTORE_ENVELOPE_FORMAT_FIELD
import com.browntowndev.enclave.core.infrastructure.data.remote.FIRESTORE_ENVELOPE_FORMAT_V2
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.remote.serverFieldHashKey
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoAtRestEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.firestore.Source
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.inject.Provider

@ExtendWith(RobolectricExtension::class)
class FirestoreLegacyCloudRewriterTest {
    private val uid = "user-1"
    private val userContent = FakeUserContentPort()
    private val telemetry = FakeTelemetry()

    /** In-memory Firestore document store keyed by full document path. */
    private val store = mutableMapOf<String, MutableMap<String, Any?>>()

    /** Every merge-set update attempted, as (path, update map). */
    private val updates = mutableListOf<Pair<String, Map<String, Any?>>>()

    /** When true, the next doc update fails once (crash-after-encrypt simulation). */
    private var failNextSet = false

    /** Server query get() count per full collection path (paging proof). */
    private val getCallCountByPath = mutableMapOf<String, Int>()

    /** When set, server gets for collections ending with this suffix fail (scan-failure simulation). */
    private var failingCollectionSuffix: String? = null

    private lateinit var rewriter: FirestoreLegacyCloudRewriter

    private lateinit var repairer: FirestoreSensitiveFieldRepairer

    private fun buildRewriter(encryption: LocalDataEncryptionService): FirestoreLegacyCloudRewriter {
        val healer = SensitivePersistenceSelfHealer(encryption)
        val repairerInstance = FirestoreSensitiveFieldRepairer(StaticSensitiveFieldCatalog(), healer, userContent)
        return FirestoreLegacyCloudRewriter(
            firestoreProvider = Provider { fakeFirestore() },
            catalog = StaticSensitiveFieldCatalog(),
            repairer = repairerInstance,
            healer = healer,
            localEncryption = encryption,
            userContentPort = userContent,
            telemetry = telemetry,
            clock = SystemClock(),
        ).also { built ->
            repairer = repairerInstance
            rewriter = built
        }
    }

    @BeforeEach
    fun setup() {
        store.clear()
        updates.clear()
        failNextSet = false
        getCallCountByPath.clear()
        failingCollectionSuffix = null
        userContent.clearCallRecords()
        userContent.plaintextByTarget.clear()
        buildRewriter(SelectiveFailureEncryption())
    }

    @Test
    fun `v1 doc is re-encrypted server-side and merged to v2 with stale snake deletes`() =
        runTest {
            seed(
                "messages/m1",
                mapOf(
                    "content" to v1("hello"),
                    "image_uris_json" to v1("[\"uri-1\"]"),
                    "role" to "user",
                ),
            )

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(1, outcome.rewrittenDocs)
            assertEquals(0, outcome.failedDocs)
            assertEquals("hello", userContent.plaintextByTarget[UserContentTarget("messages", "m1", "content")])
            assertEquals("[\"uri-1\"]", userContent.plaintextByTarget[UserContentTarget("messages", "m1", "imageUrisJson")])

            val update = updates.single { it.first == docPath("messages/m1") }.second
            assertEquals(FIRESTORE_ENVELOPE_FORMAT_V2, update[FIRESTORE_ENVELOPE_FORMAT_FIELD])
            assertTrue(update[serverFieldHashKey("content")] is String)
            assertTrue(update[serverFieldHashKey("imageUrisJson")] is String)
            // snake != serverField: the stale v1 key is deleted.
            assertTrue(update["image_uris_json"] is FieldValue, "was ${update["image_uris_json"]}")
            // snake == serverField: never deleted; putField owns that key.
            assertFalse(update["content"] is FieldValue)
            assertFalse(update.containsKey("content"))
            // Non-sensitive fields are not rewritten.
            assertFalse(update.containsKey("role"))
        }

    @Test
    fun `rerun after successful rewrite is a no-op with zero encrypt calls`() =
        runTest {
            seed("messages/m1", mapOf("content" to v1("hello")))
            rewriter.rewriteLegacyDocs(uid, MAX_DOCS)
            // The server store's putField already wrote the shared key; the
            // merged doc now carries the marker, so reruns skip it.
            store.getValue(docPath("messages/m1"))["content"] = "PCENC:v2:kms:server-envelope"
            userContent.clearCallRecords()

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(0, outcome.rewrittenDocs)
            assertEquals(0, userContent.encryptCallCount)
            assertEquals(1, updates.size)
        }

    @Test
    fun `crash after encrypt converges on rerun`() =
        runTest {
            seed("messages/m1", mapOf("content" to v1("hello")))
            failNextSet = true

            val crashed = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)
            assertEquals(0, crashed.rewrittenDocs)
            assertEquals(1, crashed.failedDocs)
            // FakeUserContentPort counts batch + per-field calls (2 per item).
            assertEquals(2, userContent.encryptCallCount)

            val retried = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)
            assertEquals(1, retried.rewrittenDocs)
            assertEquals(4, userContent.encryptCallCount)
            assertEquals("hello", userContent.plaintextByTarget[UserContentTarget("messages", "m1", "content")])
            assertEquals(FIRESTORE_ENVELOPE_FORMAT_V2, store.getValue(docPath("messages/m1"))[FIRESTORE_ENVELOPE_FORMAT_FIELD])
        }

    @Test
    fun `partially converted doc keeps the stored server envelope and hash`() =
        runTest {
            seed(
                "messages/m1",
                mapOf(
                    // Crashed prior run: putField already sealed content.
                    "content" to "PCENC:v2:kms:server-envelope",
                    serverFieldHashKey("content") to "existing-hash",
                    "image_uris_json" to v1("[\"uri-1\"]"),
                ),
            )

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(1, outcome.rewrittenDocs)
            assertFalse(UserContentTarget("messages", "m1", "content") in userContent.plaintextByTarget)
            assertEquals("[\"uri-1\"]", userContent.plaintextByTarget[UserContentTarget("messages", "m1", "imageUrisJson")])
            val update = updates.single().second
            assertEquals("existing-hash", update[serverFieldHashKey("content")])
            assertFalse(update["content"] is FieldValue)
            assertTrue(update["image_uris_json"] is FieldValue)
            assertEquals(FIRESTORE_ENVELOPE_FORMAT_V2, update[FIRESTORE_ENVELOPE_FORMAT_FIELD])
        }

    @Test
    fun `undecryptable legacy doc is skipped with bounded telemetry while others rewrite`() =
        runTest {
            seed("messages/good", mapOf("content" to v1("good-text")))
            seed("messages/bad", mapOf("content" to v1("bad-text")))

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(1, outcome.rewrittenDocs)
            assertEquals(1, outcome.failedDocs)
            assertEquals("good-text", userContent.plaintextByTarget[UserContentTarget("messages", "good", "content")])
            val failure =
                telemetry.emittedEvents
                    .filterIsInstance<OperationOutcome>()
                    .single { it.operationName.value == LEGACY_REWRITE_DOC_OPERATION }
            assertEquals(com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.VALIDATION_FAILED, failure.errorType)
        }

    @Test
    fun `api_credentials Blob converts to base64url server field`() =
        runTest {
            val keyBytes = byteArrayOf(1, 2, 3)
            seed(
                "api_credentials/c1",
                mapOf(
                    "display_name" to v1("Main"),
                    "encrypted_api_key" to Blob.fromBytes(keyBytes),
                    "credential_alias" to "alias-1",
                ),
            )

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(1, outcome.rewrittenDocs)
            // Base64url without padding of byteArrayOf(1, 2, 3).
            assertEquals("AQID", userContent.plaintextByTarget[UserContentTarget("api_credentials", "c1", "encryptedApiKey")])
            assertEquals("Main", userContent.plaintextByTarget[UserContentTarget("api_credentials", "c1", "displayName")])
            val update = updates.single().second
            assertEquals(FIRESTORE_ENVELOPE_FORMAT_V2, update[FIRESTORE_ENVELOPE_FORMAT_FIELD])
            assertTrue(update[serverFieldHashKey("encryptedApiKey")] is String)
            assertTrue(update["encrypted_api_key"] is FieldValue)
        }

    @Test
    fun `per-run cap stops conversion and reports reachedCap`() =
        runTest {
            seed("messages/m1", mapOf("content" to v1("one")))
            seed("messages/m2", mapOf("content" to v1("two")))

            val outcome = rewriter.rewriteLegacyDocs(uid, maxDocs = 1)

            assertEquals(1, outcome.rewrittenDocs)
            assertTrue(outcome.reachedCap)
            assertEquals(1, updates.size)
        }

    @Test
    fun `already-v2 docs are skipped without encrypt calls`() =
        runTest {
            seed(
                "messages/m1",
                mapOf(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("content") to "hash",
                ),
            )

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(0, outcome.rewrittenDocs)
            assertEquals(0, userContent.encryptCallCount)
            assertTrue(updates.isEmpty())
        }

    @Test
    fun `v2 api_credentials Blob is repaired without touching other hashes and hydrates to_room bytes`() =
        runTest {
            val keyBytes = byteArrayOf(9, 8, 7, 6)
            val expectedB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(keyBytes)
            val displayHashKey = serverFieldHashKey("displayName")
            val baseUrlHashKey = serverFieldHashKey("baseUrl")
            val keyHashKey = serverFieldHashKey("encryptedApiKey")
            seed(
                "api_credentials/c1",
                mapOf(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    displayHashKey to "hash-display",
                    baseUrlHashKey to "hash-base",
                    "encrypted_api_key" to Blob.fromBytes(keyBytes),
                    "credential_alias" to "alias-1",
                ),
            )

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(1, outcome.rewrittenDocs)
            assertEquals(0, outcome.failedDocs)
            assertEquals(expectedB64, userContent.plaintextByTarget[UserContentTarget("api_credentials", "c1", "encryptedApiKey")])
            val update = updates.single().second
            assertEquals(setOf(keyHashKey, "encrypted_api_key"), update.keys)
            assertTrue(update[keyHashKey] is String)
            assertTrue(update["encrypted_api_key"] is FieldValue)
            val stored = store.getValue(docPath("api_credentials/c1"))
            assertFalse(stored.containsKey("encrypted_api_key"))
            assertEquals("hash-display", stored[displayHashKey])
            assertEquals("hash-base", stored[baseUrlHashKey])
            assertEquals(update[keyHashKey], stored[keyHashKey])

            // Hydration now succeeds; Room key bytes equal the originals.
            userContent.plaintextByTarget[UserContentTarget("api_credentials", "c1", "displayName")] = "Main"
            userContent.plaintextByTarget[UserContentTarget("api_credentials", "c1", "baseUrl")] = "https://example.test"
            val hydrated = repairer.hydrateInbound("api_credentials", "c1", stored.toMap())
            val roomValue = (hydrated["encrypted_api_key"] as String).removePrefix(CryptoAtRestEncryptionService.ENVELOPE_PREFIX)
            assertEquals(expectedB64, roomValue)
            assertTrue(Base64.getUrlDecoder().decode(roomValue).contentEquals(keyBytes))
        }

    @Test
    fun `cleared shared field deletes the snake key and hydrates as cleared`() =
        runTest {
            seed(
                "messages/m2",
                mapOf(
                    "content" to "",
                    "image_uris_json" to v1("[\"uri-1\"]"),
                ),
            )

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(1, outcome.rewrittenDocs)
            val update = updates.single().second
            assertTrue(update["content"] is FieldValue, "was ${update["content"]}")
            assertTrue(update[serverFieldHashKey("content")] is FieldValue)
            assertTrue(update[serverFieldHashKey("imageUrisJson")] is String)
            assertFalse(store.getValue(docPath("messages/m2")).containsKey("content"))

            val hydrated = repairer.hydrateInbound("messages", "m2", store.getValue(docPath("messages/m2")).toMap())
            assertFalse(hydrated.containsKey("content"))
        }

    @Test
    fun `null-AAD v1 doc converts through the rewrite-seam pre-decrypt`() =
        runTest {
            buildRewriter(NullAadOnlyEncryption())
            seed("messages/m1", mapOf("content" to v1("hello-null-aad")))

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(1, outcome.rewrittenDocs)
            assertEquals(0, outcome.failedDocs)
            assertEquals("hello-null-aad", userContent.plaintextByTarget[UserContentTarget("messages", "m1", "content")])
        }

    @Test
    fun `failed docs do not starve the rewritten budget`() =
        runTest {
            seed("messages/abad", mapOf("content" to v1("bad-text")))
            seed("messages/m1", mapOf("content" to v1("one")))
            seed("messages/m2", mapOf("content" to v1("two")))

            val outcome = rewriter.rewriteLegacyDocs(uid, maxDocs = 2)

            assertEquals(2, outcome.rewrittenDocs)
            assertEquals(1, outcome.failedDocs)
            assertTrue(outcome.reachedCap)
            assertEquals(
                com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.VALIDATION_FAILED,
                outcome.firstFailureErrorType,
            )
        }

    @Test
    fun `collection scan failure is contained and later collections still rewrite`() =
        runTest {
            seed("chats/c1", mapOf("name" to v1("Chat One")))
            seed("messages/m1", mapOf("content" to v1("hello")))
            failingCollectionSuffix = "/messages"

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(1, outcome.rewrittenDocs)
            assertEquals(0, outcome.failedDocs)
            assertEquals(
                com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.UNKNOWN,
                outcome.firstFailureErrorType,
            )
        }

    @Test
    fun `two-page scan converts docs from both pages`() =
        runTest {
            repeat(201) { index ->
                seed("messages/m%03d".format(index), mapOf("content" to v1("text-$index")))
            }

            val outcome = rewriter.rewriteLegacyDocs(uid, MAX_DOCS)

            assertEquals(201, outcome.rewrittenDocs)
            assertEquals(0, outcome.failedDocs)
            assertEquals(201, updates.size)
            assertEquals(2, getCallCountByPath["users/$uid/messages"])
        }

    private fun seed(
        collectionAndId: String,
        data: Map<String, Any?>,
    ) {
        store[docPath(collectionAndId)] = data.toMutableMap()
    }

    private fun docPath(collectionAndId: String): String = "users/$uid/$collectionAndId"

    private fun v1(plaintext: String): String = "${CryptoAtRestEncryptionService.ENVELOPE_PREFIX}$plaintext"

    private fun fakeFirestore(): FirebaseFirestore {
        val firestore = mockk<FirebaseFirestore>()
        every { firestore.collection(any()) } answers { collectionRef(firstArg<String>()) }
        every { firestore.document(any()) } answers { documentRef(firstArg<String>()) }
        return firestore
    }

    private fun collectionRef(path: String): CollectionReference {
        val collection = mockk<CollectionReference>()
        every { collection.limit(any()) } answers { queryFor(path, firstArg<Long>(), null) }
        // Production paging calls startAfter on the collection query itself
        // (limit() results are temporaries), so the collection mock needs
        // the same paging stub as limit()-returned queries. The 200 limit
        // mirrors the production PAGE_SIZE the next limit() call re-applies.
        every { collection.startAfter(any<DocumentSnapshot>()) } answers {
            queryFor(path, PAGE_LIMIT, firstArg<DocumentSnapshot>().id)
        }
        return collection
    }

    /** Query fake honoring limit/startAfter over the sorted store keys (two-page proof). */
    private fun queryFor(
        path: String,
        limit: Long,
        startAfterId: String?,
    ): Query {
        val query = mockk<Query>()
        every { query.limit(any()) } answers { queryFor(path, firstArg<Long>(), startAfterId) }
        every { query.get(Source.SERVER) } answers {
            getCallCountByPath[path] = (getCallCountByPath[path] ?: 0) + 1
            val failing = failingCollectionSuffix
            if (failing != null && path.endsWith(failing)) {
                Tasks.forException(RuntimeException("simulated scan failure"))
            } else {
                Tasks.forResult(querySnapshot(path, limit, startAfterId))
            }
        }
        every { query.startAfter(any<DocumentSnapshot>()) } answers {
            queryFor(path, limit, firstArg<DocumentSnapshot>().id)
        }
        return query
    }

    private fun querySnapshot(
        collectionPath: String,
        limit: Long,
        startAfterId: String?,
    ): QuerySnapshot {
        val prefix = "$collectionPath/"
        val entries =
            store.entries
                .filter { it.key.startsWith(prefix) && !it.key.removePrefix(prefix).contains('/') }
                .sortedBy { it.key }
        val afterStart =
            if (startAfterId == null) {
                entries
            } else {
                entries.dropWhile { it.key.substringAfterLast('/') <= startAfterId }
            }
        val page = afterStart.take(limit.toInt().coerceAtLeast(0))
        val docs =
            page.map { (path, data) ->
                mockk<DocumentSnapshot>().also { snapshot ->
                    every { snapshot.id } returns path.substringAfterLast('/')
                    every { snapshot.data } returns data.toMap()
                    every { snapshot.exists() } returns true
                }
            }
        val metadata = mockk<SnapshotMetadata>()
        every { metadata.isFromCache } returns false
        val snapshot = mockk<QuerySnapshot>()
        every { snapshot.documents } returns docs
        every { snapshot.size() } returns docs.size
        every { snapshot.metadata } returns metadata
        return snapshot
    }

    private fun documentRef(path: String): DocumentReference {
        val docRef = mockk<DocumentReference>()
        every { docRef.set(any<Map<String, Any?>>(), any<SetOptions>()) } answers {
            val update = firstArg<Map<String, Any?>>()
            updates += path to update
            if (failNextSet) {
                failNextSet = false
                Tasks.forException(RuntimeException("simulated crash after encrypt"))
            } else {
                val target = store.getOrPut(path) { mutableMapOf() }
                update.forEach { (field, value) ->
                    if (value is FieldValue) target.remove(field) else target[field] = value
                }
                Tasks.forResult(null)
            }
        }
        return docRef
    }

    /** Fake device encryption that decrypts only with the null (empty) AAD. */
    private class NullAadOnlyEncryption : LocalDataEncryptionService {
        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = "${CryptoAtRestEncryptionService.ENVELOPE_PREFIX}$plaintext"

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String {
            if (aad.isNotEmpty()) throw AEADBadTagException()
            return stored.removePrefix(CryptoAtRestEncryptionService.ENVELOPE_PREFIX)
        }

        override fun isEncrypted(stored: String): Boolean =
            stored.startsWith(CryptoAtRestEncryptionService.ENVELOPE_PREFIX)
    }

    /** Fake device encryption that fails only for values marked "bad". */
    private class SelectiveFailureEncryption : LocalDataEncryptionService {
        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = "${CryptoAtRestEncryptionService.ENVELOPE_PREFIX}$plaintext"

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String {
            if (stored.contains("bad")) throw AEADBadTagException()
            return stored.removePrefix(CryptoAtRestEncryptionService.ENVELOPE_PREFIX)
        }

        override fun isEncrypted(stored: String): Boolean =
            stored.startsWith(CryptoAtRestEncryptionService.ENVELOPE_PREFIX)
    }

    private companion object {
        const val MAX_DOCS: Int = 1_000
        const val PAGE_LIMIT: Long = 200L
    }
}

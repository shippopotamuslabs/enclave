package com.browntowndev.enclave.core.infrastructure.data.remote

import com.browntowndev.enclave.application.port.content.UserContentBatchDecryptResult
import com.browntowndev.enclave.application.port.content.UserContentBatchEncryptResult
import com.browntowndev.enclave.application.port.content.UserContentEncryptItem
import com.browntowndev.enclave.application.port.content.UserContentEnrollResult
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.application.port.content.UserContentTarget
import com.google.firebase.firestore.FieldValue
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveBoundaryException
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRepairAction
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FirestoreSensitiveFieldRepairerTest {
    private val fakePort = FakeUserContentPort()
    private val repairer =
        FirestoreSensitiveFieldRepairer(
            catalog = StaticSensitiveFieldCatalog(),
            healer =
                SensitivePersistenceSelfHealer(
                    localEncryption = FakeLocalDataEncryptionService(),
                ),
            userContentPort = fakePort,
        )

    @Test
    fun encryptOutbound_messagesUsesMessageEntityOwnerInRepairMetadata() =
        runTest {
            val freshPort = FakeUserContentPort()
            val fresh =
                FirestoreSensitiveFieldRepairer(
                    catalog = StaticSensitiveFieldCatalog(),
                    healer =
                        SensitivePersistenceSelfHealer(
                            localEncryption = FakeLocalDataEncryptionService(),
                        ),
                    userContentPort = freshPort,
                )
            fresh.encryptOutbound(
                collectionPath = "messages",
                entityId = "msg-1",
                data = mapOf("content" to "hello"),
            )
            assertTrue(fresh.sanitizedEvents().any { it.ref.owner == "MessageEntity" && it.ref.field == "content" })
            assertEquals(
                "hello",
                freshPort.plaintextByTarget[UserContentTarget("messages", "msg-1", "content")],
            )
        }

    @Test
    fun encryptOutbound_sendsPlaintextToServerPort_docCarriesHashAndMarkerOnly() =
        runTest {
            val repaired =
                repairer.encryptOutbound(
                    collectionPath = "messages",
                    entityId = "msg-1",
                    data =
                        mapOf(
                            "content" to "hello",
                            "generated_media_types_json" to "[\"IMAGE\"]",
                        ),
                )

            assertFalse(repaired.containsKey("content"))
            assertEquals(FIRESTORE_ENVELOPE_FORMAT_V2, repaired[FIRESTORE_ENVELOPE_FORMAT_FIELD])
            assertTrue(repaired[serverFieldHashKey("content")] is String)
            // Non-sensitive fields pass through untouched.
            assertEquals("[\"IMAGE\"]", repaired["generated_media_types_json"])
            // No plaintext and no device-key envelope anywhere in the written doc.
            val written = repaired.values.filterIsInstance<String>()
            assertFalse(written.any { it == "hello" || it.startsWith("PCENC:v1:") }, "written=$written")
            assertEquals(
                "hello",
                fakePort.plaintextByTarget[UserContentTarget("messages", "msg-1", "content")],
            )
        }

    @Test
    fun encryptOutbound_deviceKeyEnvelopeInput_isDecryptedBeforeServerUpload() =
        runTest {
            val repaired =
                repairer.encryptOutbound(
                    collectionPath = "messages",
                    entityId = "msg-1",
                    data = mapOf("content" to "PCENC:v1:aes-gcm:hello"),
                )

            assertEquals(
                "hello",
                fakePort.plaintextByTarget[UserContentTarget("messages", "msg-1", "content")],
            )
            assertFalse(repaired.values.filterIsInstance<String>().any { it.startsWith("PCENC:v1:") })
        }

    @Test
    fun encryptOutbound_emptySensitiveField_isDroppedWithoutServerCall() =
        runTest {
            val repaired =
                repairer.encryptOutbound(
                    collectionPath = "messages",
                    entityId = "msg-1",
                    data = mapOf("content" to "", "role" to "user"),
                )

            // Cleared shared field: hash + snake deletes, no server call.
            assertEquals(FieldValue.delete(), repaired["content"])
            assertFalse(repaired.containsKey(FIRESTORE_ENVELOPE_FORMAT_FIELD))
            assertEquals("user", repaired["role"])
            assertTrue(fakePort.plaintextByTarget.isEmpty())
        }

    @Test
    fun encryptOutbound_clearedFieldWithPriorHash_emitsHashAndSnakeDeletesWhenSnakeEqualsServer() =
        runTest {
            val repaired =
                repairer.encryptOutbound(
                    collectionPath = "messages",
                    entityId = "msg-1",
                    data =
                        mapOf<String, Any?>(
                            "content" to "",
                            serverFieldHashKey("content") to "prior-hash",
                            "role" to "user",
                        ),
                )

            assertEquals(FieldValue.delete(), repaired[serverFieldHashKey("content")])
            // Cleared shared field: the snake key is delete-sent too, so a
            // prior server envelope at the shared key cannot resurface as
            // present-without-hash residue on the next hydration.
            assertEquals(FieldValue.delete(), repaired["content"])
            assertFalse(repaired.containsKey(FIRESTORE_ENVELOPE_FORMAT_FIELD))
        }

    @Test
    fun encryptOutbound_clearedFieldWithPriorHash_emitsSnakeDeleteWhenSnakeDiffersFromServer() =
        runTest {
            val repaired =
                repairer.encryptOutbound(
                    collectionPath = "messages",
                    entityId = "msg-1",
                    data =
                        mapOf<String, Any?>(
                            "content" to "hello",
                            "image_uris_json" to "",
                            serverFieldHashKey("imageUrisJson") to "prior-hash",
                        ),
                )

            assertEquals(FieldValue.delete(), repaired[serverFieldHashKey("imageUrisJson")])
            assertEquals(FieldValue.delete(), repaired["image_uris_json"])
            assertTrue(repaired[serverFieldHashKey("content")] is String)
        }

    @Test
    fun encryptOutbound_freshDocClearedField_stillEmitsHashDelete() =
        runTest {
            // Fresh doc: the cleared field keys were never in the input map at all.
            val fresh =
                repairer.encryptOutbound(
                    collectionPath = "messages",
                    entityId = "msg-2",
                    data = mapOf<String, Any?>("content" to "hi"),
                )
            assertEquals(FieldValue.delete(), fresh[serverFieldHashKey("imageUrisJson")])
            assertEquals(FieldValue.delete(), fresh["image_uris_json"])
        }

    @Test
    fun encryptOutbound_nonStringCatalogValue_failsClosed() {
        assertThrows(SensitiveBoundaryException::class.java) {
            kotlinx.coroutines.runBlocking {
                repairer.encryptOutbound(
                    collectionPath = "messages",
                    entityId = "msg-1",
                    data = mapOf<String, Any?>("content" to 42),
                )
            }
        }
    }

    @Test
    fun encryptOutbound_resultForWrongTarget_failsClosed() {
        val wrongTarget =
            StubUserContentPort(
                encryptResults =
                    listOf(
                        UserContentBatchEncryptResult("messages", "other-id", "content", ok = true, contentHashSha3Hex = "hash"),
                    ),
            )
        val strict =
            FirestoreSensitiveFieldRepairer(
                catalog = StaticSensitiveFieldCatalog(),
                healer = SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
                userContentPort = wrongTarget,
            )

        assertThrows(SensitiveBoundaryException::class.java) {
            kotlinx.coroutines.runBlocking {
                strict.encryptOutbound(
                    collectionPath = "messages",
                    entityId = "msg-1",
                    data = mapOf("content" to "hello"),
                )
            }
        }
    }

    @Test
    fun encryptOutbound_perItemServerFailure_failsClosed() {
            val failing =
                StubUserContentPort(
                    encryptResults =
                        listOf(
                            UserContentBatchEncryptResult("messages", "msg-1", "content", ok = false, error = "store_failed"),
                        ),
                )
            val strict =
                FirestoreSensitiveFieldRepairer(
                    catalog = StaticSensitiveFieldCatalog(),
                    healer = SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
                    userContentPort = failing,
                )

            assertThrows(SensitiveBoundaryException::class.java) {
                kotlinx.coroutines.runBlocking {
                    strict.encryptOutbound(
                        collectionPath = "messages",
                        entityId = "msg-1",
                        data = mapOf("content" to "hello"),
                    )
                }
            }
        }

    @Test
    fun hydrateInbound_v2Doc_decryptsViaPortAndLandsRoomEncrypted() =
        runTest {
            fakePort.plaintextByTarget[UserContentTarget("documents", "doc-1", "json")] = "{\"blocks\":[]}"
            fakePort.plaintextByTarget[UserContentTarget("documents", "doc-1", "title")] = "Plain Title"
            val doc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("json") to "hash-json",
                    serverFieldHashKey("title") to "hash-title",
                    "message_id" to "msg-1",
                )

            val hydrated = repairer.hydrateInbound("documents", "doc-1", doc)

            // Room-side path re-encrypts plaintext under the device key.
            assertEquals("PCENC:v1:aes-gcm:{\"blocks\":[]}", hydrated["json"])
            assertEquals("PCENC:v1:aes-gcm:Plain Title", hydrated["title"])
            assertEquals("msg-1", hydrated["message_id"])
        }

    @Test
    fun hydrateInbound_v2PerItemError_failsClosed() {
            val doc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("json") to "hash-json",
                    "title" to "PCENC:v1:aes-gcm:stale",
                )

            assertThrows(SensitiveBoundaryException::class.java) {
                kotlinx.coroutines.runBlocking { repairer.hydrateInbound("documents", "doc-1", doc) }
            }
        }

    @Test
    fun hydrateInbound_v2DecryptThrow_failsClosed() {
            val throwing =
                StubUserContentPort(decryptThrows = true)
            val strict =
                FirestoreSensitiveFieldRepairer(
                    catalog = StaticSensitiveFieldCatalog(),
                    healer = SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
                    userContentPort = throwing,
                )
            val doc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("content") to "hash-content",
                )

            assertThrows(SensitiveBoundaryException::class.java) {
                kotlinx.coroutines.runBlocking {
                    strict.hydrateInbound("messages", "msg-1", doc)
                }
            }
        }

    @Test
    fun hydrateInbound_v2PresentFieldWithoutHash_failsClosedBeforeDecrypt() {
        val decryptsBefore = fakePort.decryptCallCount
        val doc =
            mapOf<String, Any?>(
                FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                "json" to "PCENC:v1:aes-gcm:stale",
                "message_id" to "msg-1",
            )

        assertThrows(SensitiveBoundaryException::class.java) {
            kotlinx.coroutines.runBlocking { repairer.hydrateInbound("documents", "doc-1", doc) }
        }
        assertEquals(decryptsBefore, fakePort.decryptCallCount)
    }

    @Test
    fun hydrateInbound_v2AllFieldsAbsent_hydratesAsClearedDoc() =
        runTest {
            val doc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    "message_id" to "msg-1",
                )

            val hydrated = repairer.hydrateInbound("documents", "doc-1", doc)

            assertEquals("msg-1", hydrated["message_id"])
            assertFalse(hydrated.containsKey("json"))
            assertFalse(hydrated.containsKey("title"))
        }

    @Test
    fun hydrateInbound_transientDecryptFailure_propagatesUnwrapped() {
        val port = FakeUserContentPort()
        port.decryptBatchFailure =
            UserContentException(
                errorType = com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.HTTP_5XX,
                message = "User content unavailable.",
                httpStatus = 503,
            )
        val strict =
            FirestoreSensitiveFieldRepairer(
                catalog = StaticSensitiveFieldCatalog(),
                healer = SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
                userContentPort = port,
            )
        val doc =
            mapOf<String, Any?>(
                FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                serverFieldHashKey("content") to "hash-content",
            )

        assertThrows(UserContentException::class.java) {
            kotlinx.coroutines.runBlocking { strict.hydrateInbound("messages", "msg-1", doc) }
        }
    }

    @Test
    fun hydrateInbound_perItemNotFound_carriesBoundedErrorCode() {
        val doc =
            mapOf<String, Any?>(
                FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                serverFieldHashKey("json") to "hash-json",
            )

        val failure =
            assertThrows(SensitiveBoundaryException::class.java) {
                kotlinx.coroutines.runBlocking { repairer.hydrateInbound("documents", "doc-1", doc) }
            }
        assertEquals("not_found", failure.errorCode)
        assertEquals("json", failure.field)
        assertEquals("documents", failure.collectionPath)
        assertFalse(failure.boundedMessage().contains("doc-1"))
    }

    // ENC-1389: the legacy device-key cloud read is deleted. Markerless
    // docs that still carry catalog fields (plaintext or v1 envelopes)
    // fail closed permanently until the startup rewrite converts them.
    @Test
    fun hydrateInbound_legacyPlaintextDoc_failsClosedPermanently() {
        val failure =
            assertThrows(SensitiveBoundaryException::class.java) {
                kotlinx.coroutines.runBlocking {
                    repairer.hydrateInbound(
                        collectionPath = "documents",
                        entityId = "doc-1",
                        data = mapOf("json" to "{\"blocks\":[]}", "title" to "Plain Title", "message_id" to "msg-1"),
                    )
                }
            }
        assertEquals("legacy_envelope_format", failure.errorCode)
        assertEquals("documents", failure.collectionPath)
        assertFalse(failure.boundedMessage().contains("doc-1"))
    }

    @Test
    fun hydrateInbound_mixedState_v1EnvelopeDoc_failsClosedPermanently() {
        val failure =
            assertThrows(SensitiveBoundaryException::class.java) {
                kotlinx.coroutines.runBlocking {
                    repairer.hydrateInbound(
                        collectionPath = "documents",
                        entityId = "doc-1",
                        data = mapOf("json" to "PCENC:v1:aes-gcm:{\"blocks\":[]}", "title" to "PCENC:v1:aes-gcm:T"),
                    )
                }
            }
        assertEquals("legacy_envelope_format", failure.errorCode)
    }

    @Test
    fun hydrateInbound_markerlessDocWithoutCatalogFields_hydratesAsClearedDoc() =
        runTest {
            val hydrated =
                repairer.hydrateInbound(
                    collectionPath = "documents",
                    entityId = "doc-1",
                    data = mapOf("message_id" to "msg-1"),
                )

            assertEquals("msg-1", hydrated["message_id"])
            assertFalse(hydrated.containsKey("json"))
        }

    @Test
    fun hydrateInbound_rejectsPlaintextApiKeyFields() =
        runTest {
            val repaired =
                repairer.hydrateInbound(
                    collectionPath = "api_keys",
                    entityId = "x_search",
                    data = mapOf("api_key" to "sk-live", "alias" to "x_search"),
                )

            assertFalse(repaired.containsKey("api_key"))
            assertEquals("x_search", repaired["alias"])
            assertTrue(repairer.sanitizedEvents().any { it.action == SensitiveRepairAction.REJECTED_UNSUPPORTED_FIELD })
        }

    // ENC-1387: server targets are distinct per doc (collection + entityId + field).
    @Test
    fun encryptOutbound_differentDocIds_useDistinctServerTargets() =
        runTest {
            repairer.encryptOutbound(
                collectionPath = "documents",
                entityId = "doc-a",
                data = mapOf("json" to "x"),
            )
            repairer.encryptOutbound(
                collectionPath = "documents",
                entityId = "doc-b",
                data = mapOf("json" to "x"),
            )

            assertEquals("x", fakePort.plaintextByTarget[UserContentTarget("documents", "doc-a", "json")])
            assertEquals("x", fakePort.plaintextByTarget[UserContentTarget("documents", "doc-b", "json")])
        }

    // ENC-1393: in-memory ServerContentHashCache fake honoring the contract:
    // local plaintext only when the recorded hash equals the doc hash.
    private class FakeServerContentHashCache : com.browntowndev.enclave.core.infrastructure.data.remote.ServerContentHashCache {
        val hashByTarget = mutableMapOf<Triple<String, String, String>, String>()
        val plaintextByTarget = mutableMapOf<Triple<String, String, String>, String>()
        var recordCalls = 0
        var recordedHashes: Map<String, String> = emptyMap()
        var recordedCleared: Collection<String> = emptyList()
        var deletedEntities = mutableListOf<Pair<String, String>>()

        override suspend fun localPlaintext(
            collectionPath: String,
            entityId: String,
            snakeField: String,
            serverField: String,
            docHash: String,
        ): String? {
            val key = Triple(collectionPath, entityId, serverField)
            return if (hashByTarget[key] == docHash) plaintextByTarget[key] else null
        }

        override suspend fun recordHashes(
            collectionPath: String,
            entityId: String,
            hashes: Map<String, String>,
            clearedServerFields: Collection<String>,
        ) {
            recordCalls += 1
            recordedHashes = hashes
            recordedCleared = clearedServerFields
            hashes.forEach { (field, hash) -> hashByTarget[Triple(collectionPath, entityId, field)] = hash }
            clearedServerFields.forEach { hashByTarget.remove(Triple(collectionPath, entityId, it)) }
        }

        override suspend fun deleteEntityHashes(
            collectionPath: String,
            entityId: String,
        ) {
            deletedEntities += collectionPath to entityId
        }
    }

    private fun repairerWithCache(
        port: FakeUserContentPort,
        cache: FakeServerContentHashCache,
    ) = FirestoreSensitiveFieldRepairer(
        catalog = StaticSensitiveFieldCatalog(),
        healer = SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
        userContentPort = port,
        contentHashCache = cache,
    )

    @Test
    fun hydrateInbound_matchingSidecarHashes_skipsServerDecryptForAllFields() =
        runTest {
            val port = FakeUserContentPort()
            val cache = FakeServerContentHashCache()
            cache.hashByTarget[Triple("documents", "doc-1", "json")] = "hash-json"
            cache.plaintextByTarget[Triple("documents", "doc-1", "json")] = "{\"blocks\":[]}"
            cache.hashByTarget[Triple("documents", "doc-1", "title")] = "hash-title"
            cache.plaintextByTarget[Triple("documents", "doc-1", "title")] = "Plain Title"
            val repairing = repairerWithCache(port, cache)
            val doc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("json") to "hash-json",
                    serverFieldHashKey("title") to "hash-title",
                    "message_id" to "msg-1",
                )

            val hydrated = repairing.hydrateInbound("documents", "doc-1", doc)

            assertEquals(0, port.decryptCallCount)
            assertEquals("PCENC:v1:aes-gcm:{\"blocks\":[]}", hydrated["json"])
            assertEquals("PCENC:v1:aes-gcm:Plain Title", hydrated["title"])
        }

    @Test
    fun hydrateInbound_oneHashChanged_decryptsOnlyChangedFieldViaServer() =
        runTest {
            val port = FakeUserContentPort()
            port.plaintextByTarget[UserContentTarget("documents", "doc-1", "json")] = "{\"blocks\":[1]}"
            val cache = FakeServerContentHashCache()
            cache.hashByTarget[Triple("documents", "doc-1", "json")] = "hash-json-old"
            cache.plaintextByTarget[Triple("documents", "doc-1", "json")] = "stale-local"
            cache.hashByTarget[Triple("documents", "doc-1", "title")] = "hash-title"
            cache.plaintextByTarget[Triple("documents", "doc-1", "title")] = "Plain Title"
            val repairing = repairerWithCache(port, cache)
            val doc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("json") to "hash-json-new",
                    serverFieldHashKey("title") to "hash-title",
                    "message_id" to "msg-1",
                )

            val hydrated = repairing.hydrateInbound("documents", "doc-1", doc)

            assertEquals(1, port.decryptCallCount)
            assertEquals(listOf(UserContentTarget("documents", "doc-1", "json")), port.decryptBatchCallTargets.single())
            assertEquals("PCENC:v1:aes-gcm:{\"blocks\":[1]}", hydrated["json"])
            assertEquals("PCENC:v1:aes-gcm:Plain Title", hydrated["title"])
        }

    @Test
    fun hydrateInbound_noSidecarRow_hydratesViaServer() =
        runTest {
            val port = FakeUserContentPort()
            port.plaintextByTarget[UserContentTarget("messages", "msg-1", "content")] = "hello"
            val repairing = repairerWithCache(port, FakeServerContentHashCache())
            val doc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("content") to "hash-content",
                )

            val hydrated = repairing.hydrateInbound("messages", "msg-1", doc)

            assertEquals(1, port.decryptCallCount)
            assertEquals("PCENC:v1:aes-gcm:hello", hydrated["content"])
        }

    @Test
    fun recordHydratedContentHashes_v2Doc_recordsPresentAndClearedFields() =
        runTest {
            val cache = FakeServerContentHashCache()
            val repairing = repairerWithCache(FakeUserContentPort(), cache)
            val doc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("json") to "hash-json",
                )

            repairing.recordHydratedContentHashes("documents", "doc-1", doc)

            assertEquals(1, cache.recordCalls)
            assertEquals(mapOf("json" to "hash-json"), cache.recordedHashes)
            assertTrue(cache.recordedCleared.containsAll(listOf("title", "author", "remoteUrl")))
            assertFalse(cache.recordedCleared.contains("json"))
        }

    @Test
    fun recordHydratedContentHashes_legacyDoc_recordsNothing() =
        runTest {
            val cache = FakeServerContentHashCache()
            val repairing = repairerWithCache(FakeUserContentPort(), cache)

            repairing.recordHydratedContentHashes("documents", "doc-1", mapOf("json" to "PCENC:v1:aes-gcm:x"))

            assertEquals(0, cache.recordCalls)
        }

    @Test
    fun deleteContentHashes_delegatesToCache() =
        runTest {
            val cache = FakeServerContentHashCache()
            val repairing = repairerWithCache(FakeUserContentPort(), cache)

            repairing.deleteContentHashes("documents", "doc-1")

            assertEquals(listOf("documents" to "doc-1"), cache.deletedEntities)
        }

    private class StubUserContentPort(
        private val encryptResults: List<UserContentBatchEncryptResult>? = null,
        private val decryptThrows: Boolean = false,
    ) : UserContentPort {
        override suspend fun enroll(): UserContentEnrollResult = UserContentEnrollResult.Enrolled(true)

        override suspend fun encryptField(
            target: UserContentTarget,
            plaintext: String,
        ) = error("unused")

        override suspend fun decryptField(target: UserContentTarget): String = error("unused")

        override suspend fun encryptBatch(items: List<UserContentEncryptItem>): List<UserContentBatchEncryptResult> =
            encryptResults ?: items.map {
                UserContentBatchEncryptResult(it.target.collection, it.target.entityId, it.target.field, ok = true, contentHashSha3Hex = "hash")
            }

        override suspend fun decryptBatch(targets: List<UserContentTarget>): List<UserContentBatchDecryptResult> {
            if (decryptThrows) throw RuntimeException("transport down")
            return targets.map {
                UserContentBatchDecryptResult(it.collection, it.entityId, it.field, ok = true, plaintext = "plain")
            }
        }

        override suspend fun encryptChunk(
            entityId: String,
            index: Int,
            bytes: ByteArray,
        ) = error("unused")

        override suspend fun decryptChunk(
            entityId: String,
            index: Int,
            envelope: String?,
        ): ByteArray = error("unused")
    }

    private class FakeLocalDataEncryptionService : LocalDataEncryptionService {
        override fun encryptString(plaintext: String): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun decryptString(stored: String): String = stored.removePrefix("PCENC:v1:aes-gcm:")

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String = stored.removePrefix("PCENC:v1:aes-gcm:")

        override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:")

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = encryptString(plaintext)
    }
}

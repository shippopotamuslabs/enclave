@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ApiCredentialsSyncHandlerTest {
    @Test
    fun `SCN-SYNC-001 Credentials Firestore Payload Excludes Model`() =
        runTest {
            val handler = ApiCredentialsSyncHandler(createContext())
            val entity =
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-1"),
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "openai-main",
                )

            val payload = handler.toFirestore(entity)

            assertFalse(payload.containsKey("model_id"))
            assertFalse(payload.containsKey("is_multimodal"))
            // ENC-557/Chomp: retired field rides the merge-set payload as a
            // delete sentinel so legacy remote values are shed on push.
            assertTrue(payload["api_key_signature"] is com.google.firebase.firestore.FieldValue)
        }

    @Test
    fun `ENC-557 enrolled marker payload carries no signature and no key blob`() =
        runTest {
            val handler = ApiCredentialsSyncHandler(createContext())
            val entity =
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-vaulted"),
                    displayName = "Vaulted",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "vaulted:cred-9",
                    encryptedApiKey = null,
                )

            val payload = handler.toFirestore(entity)

            assertTrue(payload["api_key_signature"] is com.google.firebase.firestore.FieldValue)
            assertEquals(null, payload["encrypted_api_key"])
            assertEquals("vaulted:cred-9", payload["credential_alias"])
        }

    @Test
    fun `SCN-SYNC-003 Credentials fromFirestore Ignores Legacy Model Fields`() {
        val handler = ApiCredentialsSyncHandler(createContext())
        val doc =
            mockCredentialsDocument(
                entityId = "cred-legacy",
                data =
                    mapOf(
                        "provider" to "OPENAI",
                        "credential_alias" to "openai-main",
                        "model_id" to "legacy-model",
                        "is_multimodal" to true,
                        "created_at" to 0L,
                        "updated_at" to 0L,
                        "deleted" to false,
                        "display_name" to "PCENC:v1:aes-gcm:Test",
                    ),
            )

        val entity = handler.fromFirestore(doc)

        assertEquals(ApiCredentialsId("cred-legacy"), entity.id)
        assertEquals("openai-main", entity.credentialAlias)
        assertEquals(ApiProvider.OPENAI, entity.provider)
    }

    @Test
    fun `upsertLocal hydrates ApiKeyManager from encryptedApiKey when vault is unlocked`() =
        runTest {
            val apiCredentialsDao = FakeApiCredentialsDao()
            val apiKeyManager = testApiKeyManager(scope = this)
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
                    decryptResult = Result.success("sk-synced-123")
                }
            val handler =
                ApiCredentialsSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(apiCredentialsDao = apiCredentialsDao),
                        cryptoManager = cryptoManager,
                        apiKeyManager = apiKeyManager,
                    ),
                )
            val entity =
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-fast"),
                    displayName = "Muse Ember",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "api-cred-fast",
                    encryptedApiKey = "encrypted".toByteArray(),
                    updatedAt = 200L,
                )

            handler.upsertLocal(
                entity = entity,
                doc = mockCredentialsDocument(entityId = "cred-fast", data = emptyMap()),
                overwrite = false,
            )

            assertEquals("sk-synced-123", apiKeyManager.get("api-cred-fast"))
            apiKeyManager.claimPending()
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
        }

    @Test
    fun `upsertLocal leaves ApiKeyManager untouched when vault is locked`() =
        runTest {
            val apiCredentialsDao = FakeApiCredentialsDao()
            val apiKeyManager = testApiKeyManager(scope = this)
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = false
                    decryptResult = Result.success("sk-should-not-hydrate")
                }
            val handler =
                ApiCredentialsSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(apiCredentialsDao = apiCredentialsDao),
                        cryptoManager = cryptoManager,
                        apiKeyManager = apiKeyManager,
                    ),
                )
            val entity =
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-locked"),
                    displayName = "Muse Ember",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "api-cred-locked",
                    encryptedApiKey = "encrypted".toByteArray(),
                    updatedAt = 200L,
                )

            handler.upsertLocal(
                entity = entity,
                doc = mockCredentialsDocument(entityId = "cred-locked", data = emptyMap()),
                overwrite = false,
            )

            assertNull(apiKeyManager.get("api-cred-locked"))
        }

    @Test
    fun `upsertLocal self-heals missing ApiKeyManager key when local row is newer`() =
        runTest {
            val apiCredentialsDao = FakeApiCredentialsDao()
            val localEntity =
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-newer"),
                    displayName = "Muse Ember",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "api-cred-newer",
                    encryptedApiKey = "encrypted".toByteArray(),
                    updatedAt = 500L,
                )
            apiCredentialsDao.upsert(localEntity)
            val apiKeyManager = testApiKeyManager(scope = this)
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
                    decryptResult = Result.success("sk-healed-999")
                }
            val handler =
                ApiCredentialsSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(apiCredentialsDao = apiCredentialsDao),
                        cryptoManager = cryptoManager,
                        apiKeyManager = apiKeyManager,
                    ),
                )

            handler.upsertLocal(
                entity = localEntity.copy(updatedAt = 100L),
                doc = mockCredentialsDocument(entityId = "cred-newer", data = emptyMap()),
                overwrite = false,
            )

            assertEquals("sk-healed-999", apiKeyManager.get("api-cred-newer"))
        }

    @Test
    fun `upsertLocal purges ApiKeyManager when remote credential is deleted`() =
        runTest {
            val apiCredentialsDao = FakeApiCredentialsDao()
            val apiKeyManager = testApiKeyManager(scope = this)
            apiKeyManager.saveFromRemote("api-cred-revoked", "sk-revoked-secret")
            val handler =
                ApiCredentialsSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(apiCredentialsDao = apiCredentialsDao),
                        apiKeyManager = apiKeyManager,
                    ),
                )
            val deletedEntity =
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-revoked"),
                    displayName = "Revoked",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "api-cred-revoked",
                    updatedAt = 300L,
                    deleted = true,
                )

            handler.upsertLocal(
                entity = deletedEntity,
                doc = mockCredentialsDocument(entityId = "cred-revoked", data = emptyMap()),
                overwrite = false,
            )

            assertNull(apiKeyManager.get("api-cred-revoked"))
        }

    @Test
    fun `upsertLocal purges previous alias when remote credential renames alias`() =
        runTest {
            val apiCredentialsDao = FakeApiCredentialsDao()
            apiCredentialsDao.upsert(
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-rename"),
                    displayName = "Renamed",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "alias-old",
                    updatedAt = 100L,
                ),
            )
            val apiKeyManager = testApiKeyManager(scope = this)
            apiKeyManager.saveFromRemote("alias-old", "sk-old")
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
                    decryptResult = Result.success("sk-new")
                }
            val handler =
                ApiCredentialsSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(apiCredentialsDao = apiCredentialsDao),
                        cryptoManager = cryptoManager,
                        apiKeyManager = apiKeyManager,
                    ),
                )

            handler.upsertLocal(
                entity =
                    ApiCredentialsEntity(
                        id = ApiCredentialsId("cred-rename"),
                        displayName = "Renamed",
                        provider = ApiProvider.OPENROUTER,
                        credentialAlias = "alias-new",
                        encryptedApiKey = "encrypted".toByteArray(),
                        updatedAt = 200L,
                    ),
                doc = mockCredentialsDocument(entityId = "cred-rename", data = emptyMap()),
                overwrite = false,
            )

            assertNull(apiKeyManager.get("alias-old"))
            assertEquals("sk-new", apiKeyManager.get("alias-new"))
        }

    @Test
    fun `deleteLocal purges ApiKeyManager before soft-deleting credential`() =
        runTest {
            val apiCredentialsDao = FakeApiCredentialsDao()
            val credId = ApiCredentialsId("cred-delete-local")
            apiCredentialsDao.upsert(
                ApiCredentialsEntity(
                    id = credId,
                    displayName = "To Delete",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "alias-delete-local",
                    updatedAt = 100L,
                ),
            )
            val apiKeyManager = testApiKeyManager(scope = this)
            apiKeyManager.saveFromRemote("alias-delete-local", "sk-to-delete")
            val handler =
                ApiCredentialsSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(apiCredentialsDao = apiCredentialsDao),
                        apiKeyManager = apiKeyManager,
                    ),
                )

            handler.deleteLocal(credId.value)

            assertNull(apiKeyManager.get("alias-delete-local"))
            assertNull(apiCredentialsDao.getById(credId))
        }

    // ENC-1389: the key bytes ride the server boundary as base64url text.
    @Test
    fun `toFirestore encodes key bytes as base64url string not Blob`() =
        runTest {
            val handler = ApiCredentialsSyncHandler(createContext())
            val entity =
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-1"),
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "openai-main",
                    encryptedApiKey = byteArrayOf(1, 2, 3),
                )

            val payload = handler.toFirestore(entity)

            assertEquals("AQID", payload["encrypted_api_key"])
        }

    @Test
    fun `fromFirestore decodes hydrated base64url key bytes back to the original bytes`() {
        val handler = ApiCredentialsSyncHandler(createContext())
        val doc =
            mockCredentialsDocument(
                entityId = "cred-1",
                data =
                    mapOf(
                        "provider" to "OPENAI",
                        "credential_alias" to "openai-main",
                        "created_at" to 0L,
                        "updated_at" to 0L,
                        "deleted" to false,
                        "display_name" to "PCENC:v1:aes-gcm:Test",
                        // Hydrated v2 shape: plaintext base64url re-encrypted
                        // for Room by the boundary repair step.
                        "encrypted_api_key" to "PCENC:v1:aes-gcm:AQID",
                    ),
            )

        val entity = handler.fromFirestore(doc)

        assertTrue(byteArrayOf(1, 2, 3).contentEquals(entity.encryptedApiKey ?: ByteArray(0)))
    }

    private fun mockCredentialsDocument(
        entityId: String,
        data: Map<String, Any?>,
    ): DocumentSnapshot {
        val parent = mockk<CollectionReference>(relaxed = true)
        every { parent.id } returns "api_credentials"
        val reference = mockk<DocumentReference>(relaxed = true)
        every { reference.parent } returns parent
        val doc = mockk<DocumentSnapshot>(relaxed = true)
        every { doc.id } returns entityId
        every { doc.reference } returns reference
        data.forEach { (field, value) ->
            when (value) {
                is String -> every { doc.getString(field) } returns value
                is Long -> every { doc.getLong(field) } returns value
                is Boolean -> every { doc.getBoolean(field) } returns value
                null -> every { doc.getString(field) } returns null
            }
        }
        every { doc.getBlob("encrypted_api_key") } returns null
        every { doc.getString("base_url") } returns null
        return doc
    }

    private fun createContext(): FirestoreSyncContext = testSyncContext()
}

@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FakePreferencesDataStore
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ApiKeySyncHandlerTest {
    @Test
    fun `ENC-557 claimed vault-marker value is dropped from api_keys sync`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            // Claim a normal device key first, then simulate the stored value
            // becoming an enrolled marker before the claimed sync runs.
            apiKeyManager.save("media-main", "media-secret")
            apiKeyManager.save("tts-main", "tts-secret")
            testScheduler.advanceUntilIdle()
            apiKeyManager.claimPending()
            apiKeyManager.saveFromRemote("media-main", "vaulted:cred-media-1")
            val handler =
                ApiKeySyncHandler(
                    testSyncContext(
                        apiKeyManager = apiKeyManager,
                        cryptoManager = FakeCryptoManagerPort(),
                    ),
                )

            val claimed = handler.getClaimedForSync()

            assertEquals(listOf("tts-main" to "tts-secret"), claimed)
            assertEquals(setOf("tts-main"), apiKeyManager.getClaimedSyncAliases())
        }

    @Test
    fun `ENC-1100 CAC password alias is dropped from api_keys sync`() =
        runTest {
            // Seed the pre-ENC-1100 claimed state directly: a CAC alias
            // claimed by the old app version before the exemption landed.
            val claimedSyncKey =
                androidx.datastore.preferences.core
                    .stringSetPreferencesKey("byok_api_keys_claimed_sync")
            val dataStore =
                FakePreferencesDataStore(
                    androidx.datastore.preferences.core.preferencesOf(
                        claimedSyncKey to setOf(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "media-main"),
                    ),
                )
            val apiKeyManager = testApiKeyManager(dataStore = dataStore, scope = this)
            apiKeyManager.saveFromRemote(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "cac-secret")
            apiKeyManager.saveFromRemote("media-main", "media-secret")
            val handler =
                ApiKeySyncHandler(
                    testSyncContext(
                        apiKeyManager = apiKeyManager,
                        cryptoManager = FakeCryptoManagerPort(),
                    ),
                )

            val claimed = handler.getClaimedForSync()

            assertEquals(listOf("media-main" to "media-secret"), claimed)
            assertEquals(setOf("media-main"), apiKeyManager.getClaimedSyncAliases())
            assertEquals("cac-secret", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
        }

    @Test
    fun `ENC-1100 legacy CAC doc decodes but upsertLocal skips without saving`() =
        runTest {
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    decryptResult = Result.success("cac-secret")
                }
            val apiKeyManager = testApiKeyManager(scope = this)
            val handler =
                ApiKeySyncHandler(
                    testSyncContext(
                        apiKeyManager = apiKeyManager,
                        cryptoManager = cryptoManager,
                    ),
                )
            val doc = mockApiKeyDocument(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)

            // Decode must succeed (a null here wedges the store applier);
            // the skip happens in upsertLocal as a typed outcome, and the
            // legacy synced plaintext never lands in the local store.
            val decoded = handler.fromFirestore(doc)
            assertEquals(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS to "cac-secret", decoded)

            val outcome = handler.upsertLocal(decoded!!, doc, overwrite = false)

            assertTrue(outcome is UpsertLocalOutcome.Skipped)
            assertEquals(null, apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
        }

    @Test
    fun `ENC-1100 remote CAC delete echo does not wipe the local copy`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            apiKeyManager.saveFromRemote(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "cac-secret")
            val handler =
                ApiKeySyncHandler(
                    testSyncContext(
                        apiKeyManager = apiKeyManager,
                        cryptoManager = FakeCryptoManagerPort(),
                    ),
                )

            handler.deleteLocal(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)

            assertEquals("cac-secret", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))

            // A non-exempt alias still deletes locally on remote echo.
            apiKeyManager.saveFromRemote("media-main", "media-secret")
            handler.deleteLocal("media-main")
            assertEquals(null, apiKeyManager.get("media-main"))
        }

    @Test
    fun `ENC-557 enrolled search doc decodes but upsertLocal skips without saving`() =
        runTest {
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    decryptResult = Result.success("vaulted:cred-tavily-1")
                }
            val apiKeyManager = testApiKeyManager(scope = this)
            val handler =
                ApiKeySyncHandler(
                    testSyncContext(
                        apiKeyManager = apiKeyManager,
                        cryptoManager = cryptoManager,
                    ),
                )
            val doc = mockApiKeyDocument(ApiKeyManager.TAVILY_SEARCH_ALIAS)

            // Chomp fix: decode must succeed (a null here wedges the store
            // applier); the skip happens in upsertLocal as a typed outcome.
            val decoded = handler.fromFirestore(doc)
            assertEquals(ApiKeyManager.TAVILY_SEARCH_ALIAS to "vaulted:cred-tavily-1", decoded)

            val outcome = handler.upsertLocal(decoded!!, doc, overwrite = false)

            assertTrue(outcome is UpsertLocalOutcome.Skipped)
            assertEquals(null, apiKeyManager.get(ApiKeyManager.TAVILY_SEARCH_ALIAS))
        }

    @Test
    fun `fromFirestore returns device key for non-enrolled alias`() {
        val cryptoManager =
            FakeCryptoManagerPort().apply {
                decryptResult = Result.success("media-secret")
            }
        val handler =
            ApiKeySyncHandler(
                testSyncContext(
                    apiKeyManager = testApiKeyManager(),
                    cryptoManager = cryptoManager,
                ),
            )

        val result = handler.fromFirestore(mockApiKeyDocument("media-main"))

        assertEquals("media-main" to "media-secret", result)
    }

    private fun mockApiKeyDocument(alias: String): DocumentSnapshot {
        val doc = mockk<DocumentSnapshot>(relaxed = true)
        every { doc.id } returns alias
        every { doc.getBlob("encrypted_key") } returns Blob.fromBytes(byteArrayOf(1, 2, 3))
        return doc
    }
}

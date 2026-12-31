@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FakePreferencesDataStore
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceLockedException
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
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
            val claimedSyncKey =
                androidx.datastore.preferences.core
                    .stringSetPreferencesKey(ApiKeyManager.CLAIMED_SYNC_KEY_NAME)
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
                    isDeviceKeyAvailableValue = true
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

            apiKeyManager.saveFromRemote("media-main", "media-secret")
            handler.deleteLocal("media-main")
            assertEquals(null, apiKeyManager.get("media-main"))

            apiKeyManager.saveFromRemote(ApiKeyManager.TAVILY_SEARCH_ALIAS, "vaulted:cred-1")
            handler.deleteLocal(ApiKeyManager.TAVILY_SEARCH_ALIAS)
            assertEquals(null, apiKeyManager.get(ApiKeyManager.TAVILY_SEARCH_ALIAS))
        }

    @Test
    fun `ENC-557 enrolled search doc decodes but upsertLocal skips without saving`() =
        runTest {
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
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
                isDeviceKeyAvailableValue = true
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

    @Test
    fun `fromFirestore throws SensitivePersistenceLockedException when vault is locked`() {
        val cryptoManager =
            FakeCryptoManagerPort().apply {
                isDeviceKeyAvailableValue = false
                decryptResult = Result.failure(IllegalStateException("No DEK cached"))
            }
        val handler =
            ApiKeySyncHandler(
                testSyncContext(
                    apiKeyManager = testApiKeyManager(),
                    cryptoManager = cryptoManager,
                ),
            )

        assertThrows(SensitivePersistenceLockedException::class.java) {
            handler.fromFirestore(mockApiKeyDocument("media-main"))
        }
    }

    @Test
    fun `fromFirestore throws SensitivePersistenceLockedException when vault locks during decrypt`() {
        val delegate =
            com.browntowndev.enclave.core.testing.FakeCryptoManagerPort().apply {
                isDeviceKeyAvailableValue = true
            }
        val cryptoManager =
            object : com.browntowndev.enclave.application.port.security.CryptoManagerPort by delegate {
                override fun decrypt(
                    ciphertext: ByteArray,
                    aad: ByteArray?,
                ): Result<String> {
                    delegate.isDeviceKeyAvailableValue = false
                    return Result.failure(IllegalStateException("No DEK cached"))
                }
            }
        val handler =
            ApiKeySyncHandler(
                testSyncContext(
                    apiKeyManager = testApiKeyManager(),
                    cryptoManager = cryptoManager,
                ),
            )

        assertThrows(SensitivePersistenceLockedException::class.java) {
            handler.fromFirestore(mockApiKeyDocument("media-main"))
        }
    }

    private fun mockApiKeyDocument(alias: String): DocumentSnapshot {
        val doc = mockk<DocumentSnapshot>(relaxed = true)
        every { doc.id } returns alias
        every { doc.getBlob("encrypted_key") } returns Blob.fromBytes(byteArrayOf(1, 2, 3))
        return doc
    }
}

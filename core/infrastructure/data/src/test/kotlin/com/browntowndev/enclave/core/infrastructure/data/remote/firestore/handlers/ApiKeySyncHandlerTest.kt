@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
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
    fun `ENC-557 CAC password alias still syncs`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "cac-secret")
            testScheduler.advanceUntilIdle()
            apiKeyManager.claimPending()
            val handler =
                ApiKeySyncHandler(
                    testSyncContext(
                        apiKeyManager = apiKeyManager,
                        cryptoManager = FakeCryptoManagerPort(),
                    ),
                )

            val claimed = handler.getClaimedForSync()

            assertEquals(listOf(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS to "cac-secret"), claimed)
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

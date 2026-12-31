package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.FakeApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testApiKeyManager
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ApiKeyProviderImplTest {
    @Test
    fun `returns cached key from ApiKeyManager without falling back to Room`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            apiKeyManager.saveFromRemote("openrouter-main", "sk-cached-123")
            val dao = FakeApiCredentialsDao()
            val cryptoManager = FakeCryptoManagerPort().apply { isDeviceKeyAvailableValue = true }
            val provider = ApiKeyProviderImpl(apiKeyManager, dao, cryptoManager)

            val result = provider.getApiKey("openrouter-main")

            assertEquals("sk-cached-123", result)
            assertTrue(cryptoManager.decryptCalls.isEmpty())
        }

    @Test
    fun `recovers AAD-bound key from Room and self-heals ApiKeyManager without marking pending sync`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            val dao = FakeApiCredentialsDao()
            val credId = ApiCredentialsId("cred-1")
            dao.upsert(
                ApiCredentialsEntity(
                    id = credId,
                    displayName = "Muse Ember",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "openrouter-main",
                    encryptedApiKey = "cipher".toByteArray(),
                ),
            )
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
                    decryptResult = Result.success("  sk-restored-456  ")
                }
            val provider = ApiKeyProviderImpl(apiKeyManager, dao, cryptoManager)

            val result = provider.getApiKey("  openrouter-main  ")

            assertEquals("sk-restored-456", result)
            assertEquals("sk-restored-456", apiKeyManager.get("openrouter-main"))
            assertEquals(1, cryptoManager.decryptCalls.size)
            assertTrue(
                cryptoManager.decryptCalls
                    .single()
                    .second
                    .contentEquals(AadContext("ApiCredentialsEntity", "encryptedApiKey", credId.value).toBytes()),
            )
            apiKeyManager.claimPending()
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
        }

    @Test
    fun `recovers legacy null-AAD key from Room when AAD decryption fails`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            val dao = FakeApiCredentialsDao()
            val credId = ApiCredentialsId("cred-legacy")
            dao.upsert(
                ApiCredentialsEntity(
                    id = credId,
                    displayName = "Legacy OpenAI",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "openai-legacy",
                    encryptedApiKey = "legacy-cipher".toByteArray(),
                ),
            )
            val cryptoManager =
                object : com.browntowndev.enclave.application.port.security.CryptoManagerPort by FakeCryptoManagerPort() {
                    override fun isDeviceKeyAvailable(): Boolean = true

                    override fun decrypt(
                        ciphertext: ByteArray,
                        aad: ByteArray?,
                    ): Result<String> =
                        if (aad == null) {
                            Result.success("sk-legacy-789")
                        } else {
                            Result.failure(IllegalStateException("AEADBadTagException"))
                        }
                }
            val provider = ApiKeyProviderImpl(apiKeyManager, dao, cryptoManager)

            val result = provider.getApiKey("openai-legacy")

            assertEquals("sk-legacy-789", result)
            assertEquals("sk-legacy-789", apiKeyManager.get("openai-legacy"))
        }

    @Test
    fun `returns null when vault is locked or encrypted blob is missing or corrupt`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            val dao = FakeApiCredentialsDao()
            dao.upsert(
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-locked"),
                    displayName = "Locked",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "locked-alias",
                    encryptedApiKey = "cipher".toByteArray(),
                ),
            )
            val lockedCrypto =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = false
                    decryptResult = Result.success("sk-should-not-read")
                }
            val lockedProvider = ApiKeyProviderImpl(apiKeyManager, dao, lockedCrypto)
            assertNull(lockedProvider.getApiKey("locked-alias"))

            val failingCrypto =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
                    decryptResult = Result.failure(IllegalStateException("corrupt"))
                }
            val failingProvider = ApiKeyProviderImpl(apiKeyManager, dao, failingCrypto)
            assertNull(failingProvider.getApiKey("locked-alias"))
            assertNull(apiKeyManager.get("locked-alias"))
        }

    @Test
    fun `refreshes stale cached key when unlocked Room credential holds a rotated key`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            apiKeyManager.saveFromRemote("openrouter-rotated", "sk-old-revoked")
            val dao = FakeApiCredentialsDao()
            dao.upsert(
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-rotated"),
                    displayName = "OpenRouter Rotated",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "openrouter-rotated",
                    encryptedApiKey = "rotated-cipher".toByteArray(),
                ),
            )
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
                    decryptResult = Result.success("sk-new-rotated-999")
                }
            val provider = ApiKeyProviderImpl(apiKeyManager, dao, cryptoManager)

            val result = provider.getApiKey("openrouter-rotated")

            assertEquals("sk-new-rotated-999", result)
            assertEquals("sk-new-rotated-999", apiKeyManager.get("openrouter-rotated"))
            apiKeyManager.claimPending()
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
        }

    @Test
    fun `hasApiKey is true for a manager-only key`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            apiKeyManager.saveFromRemote("openrouter-main", "[REDACTED]")
            val provider =
                ApiKeyProviderImpl(apiKeyManager, FakeApiCredentialsDao(), FakeCryptoManagerPort().apply { isDeviceKeyAvailableValue = true })

            assertTrue(provider.hasApiKey("openrouter-main"))
            assertTrue(provider.hasApiKey("  openrouter-main  "))
        }

    @Test
    fun `hasApiKey is true for a blob-only key that decrypts to non-blank`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            val dao = FakeApiCredentialsDao()
            dao.upsert(
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-1"),
                    displayName = "Muse Ember",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "openrouter-main",
                    encryptedApiKey = "cipher".toByteArray(),
                ),
            )
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
                    decryptResult = Result.success("[REDACTED]")
                }
            val provider = ApiKeyProviderImpl(apiKeyManager, dao, cryptoManager)

            assertTrue(provider.hasApiKey("openrouter-main"))
        }

    @Test
    fun `hasApiKey is false when absent, blank-aliased, or the blob does not decrypt`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            val dao = FakeApiCredentialsDao()
            dao.upsert(
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-1"),
                    displayName = "Locked",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "locked-alias",
                    encryptedApiKey = "cipher".toByteArray(),
                ),
            )
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
                    decryptResult = Result.failure(IllegalStateException("corrupt"))
                }
            val provider = ApiKeyProviderImpl(apiKeyManager, dao, cryptoManager)

            assertFalse(provider.hasApiKey("missing-alias"))
            assertFalse(provider.hasApiKey("locked-alias"))
            assertFalse(provider.hasApiKey("  "))
        }

    @Test
    fun `returns cached key when vault is locked even if Room credential exists`() =
        runTest {
            val apiKeyManager = testApiKeyManager(scope = this)
            apiKeyManager.saveFromRemote("openrouter-locked-cache", "sk-cached-while-locked")
            val dao = FakeApiCredentialsDao()
            dao.upsert(
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-locked-cache"),
                    displayName = "OpenRouter",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "openrouter-locked-cache",
                    encryptedApiKey = "rotated-cipher".toByteArray(),
                ),
            )
            val lockedCrypto =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = false
                    decryptResult = Result.success("sk-should-not-decrypt")
                }
            val provider = ApiKeyProviderImpl(apiKeyManager, dao, lockedCrypto)

            val result = provider.getApiKey("openrouter-locked-cache")

            assertEquals("sk-cached-while-locked", result)
            assertTrue(lockedCrypto.decryptCalls.isEmpty())
        }
}

package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCaseImpl
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraft
import com.browntowndev.enclave.application.usecase.settings.SaveApiProviderDraftUseCase
import com.browntowndev.enclave.core.infrastructure.data.FakeApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy
import com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.isByokVaulted
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@Tag("slow")
class ApiModelRepositoryImplTest {
    private lateinit var repo: ApiModelRepositoryImpl
    private lateinit var database: FakeEnclaveDatabase
    private lateinit var credentialsDao: ApiCredentialsDao
    private lateinit var configurationsDao: ApiModelConfigurationsDao
    private val apiKeyManager = FakeApiKeyManager()
    private val cryptoManager = FakeCryptoManagerPort()

    private val testDek = ByteArray(32) { 0x5A }
    private lateinit var syncTrigger: RecordingCloudSyncTrigger
    private val localEncryption = FakeLocalDataEncryptionService()
    private val healer: SensitivePersistenceSelfHealer = testSensitiveSelfHealer(localEncryption)

    @BeforeEach
    fun setup() {
        database = FakeEnclaveDatabase()
        credentialsDao = database.apiCredentialsDao()
        configurationsDao = database.apiModelConfigurationsDao()
        syncTrigger = RecordingCloudSyncTrigger()
        cryptoManager.hasCachedKeyValue = true
        cryptoManager.cachedDekValue = testDek.copyOf()
        cryptoManager.encryptResult = Result.success(ByteArray(0))

        repo =
            ApiModelRepositoryImpl(
                syncTrigger = syncTrigger,
                apiCredentialsDao = credentialsDao,
                apiModelConfigurationsDao = configurationsDao,
                apiKeyManager = apiKeyManager,
                cryptoManager = cryptoManager,
                healer = healer,
                readRepairApplier = database.realReadRepairApplier(),
            )
    }

    /** Seeds an active credentials row so configuration foreign keys resolve. */
    private suspend fun seedCredentials(
        id: String,
        alias: String = "cred-$id",
    ) {
        credentialsDao.insert(
            ApiCredentialsEntity(
                id = ApiCredentialsId(id),
                displayName = "Seed",
                provider = ApiProvider.OPENAI,
                credentialAlias = alias,
            ),
        )
    }

    @Test
    fun `SCN-REPO-003 Two Presets One Credential By Alias Identity`() =
        runTest {
            val baseUrl = "https://api.deepseek.com"

            val credId =
                repo.saveCredentials(
                    ApiCredentials(
                        id = ApiCredentialsId(""),
                        displayName = "DeepSeek Shared",
                        provider = ApiProvider.OPENAI,
                        baseUrl = baseUrl,
                        credentialAlias = "deepseek-main",
                    ),
                    apiKey = "shared",
                )

            repo.saveConfiguration(
                ApiModelConfiguration(
                    apiCredentialsId = credId,
                    modelId = "deepseek-chat",
                    displayName = "Chat",
                ),
            )

            val matched =
                repo.findMatchingCredentials(
                    provider = ApiProvider.OPENAI,
                    baseUrl = baseUrl,
                    identityAlias = "deepseek-main",
                )
            assertEquals(credId, matched?.id)

            repo.saveConfiguration(
                ApiModelConfiguration(
                    apiCredentialsId = requireNotNull(matched).id,
                    modelId = "kimi-k2",
                    displayName = "Kimi",
                ),
            )

            val storedCredentials = credentialsDao.getAll()
            assertEquals(1, storedCredentials.size)
            val storedConfigs = configurationsDao.getAllForCredentials(credId)
            assertEquals(2, storedConfigs.size)
            assertTrue(storedConfigs.all { it.apiCredentialsId == credId })
            assertEquals(setOf("deepseek-chat", "kimi-k2"), storedConfigs.map { it.modelId }.toSet())
        }

    @Test
    fun `SCN-REPO-001 saveCredentials Without Model Fields`() =
        runTest {
            val creds =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    baseUrl = "https://api.openai.com/v1",
                    credentialAlias = "my_key",
                )

            val id = repo.saveCredentials(creds, "sk-test")

            assertTrue(id.value.isNotEmpty())
            val stored = credentialsDao.getById(id)!!
            assertEquals("my_key", stored.credentialAlias)
            assertEquals("PCENC:v1:aes-gcm:Test", stored.displayName)
            assertEquals(ApiProvider.OPENAI, stored.provider)
            assertEquals("PCENC:v1:aes-gcm:https://api.openai.com/v1", stored.baseUrl)
            assertEquals("sk-test", apiKeyManager.get("my_key"))
        }

    @Test
    fun `saveCredentials generates credential alias when draft alias is blank`() =
        runTest {
            val id =
                repo.saveCredentials(
                    ApiCredentials(
                        id = ApiCredentialsId(""),
                        displayName = "Test",
                        provider = ApiProvider.OPENAI,
                        baseUrl = "https://api.openai.com/v1",
                        credentialAlias = "",
                    ),
                    apiKey = "sk-test",
                )

            val expectedAlias = "api-${id.value}"
            assertEquals(expectedAlias, credentialsDao.getById(id)?.credentialAlias)
            assertEquals("sk-test", apiKeyManager.get(expectedAlias))
        }

    @Test
    fun `save credentials with API key fails closed when encryption is locked`() =
        runTest {
            val lockedRepository =
                ApiModelRepositoryImpl(
                    syncTrigger = syncTrigger,
                    apiCredentialsDao = credentialsDao,
                    apiModelConfigurationsDao = configurationsDao,
                    apiKeyManager = apiKeyManager,
                    cryptoManager = cryptoManager,
                    healer = testSensitiveSelfHealer(LockedLocalDataEncryptionService()),
                    readRepairApplier = database.realReadRepairApplier(),
                )
            val creds =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "my_key",
                )

            assertThrows<IllegalStateException> {
                lockedRepository.saveCredentials(creds, "sk-test", null)
            }

            assertTrue(credentialsDao.getAll().isEmpty())
            assertNull(apiKeyManager.get("my_key"))
        }

    @Test
    fun `delete credentials removes both entity and key`() =
        runTest {
            val credId = ApiCredentialsId("1")
            credentialsDao.insert(
                ApiCredentialsEntity(
                    id = credId,
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "my_key",
                ),
            )
            repo.saveConfiguration(
                ApiModelConfiguration(
                    apiCredentialsId = credId,
                    modelId = "gpt-4o",
                    displayName = "Cfg",
                ),
            )
            apiKeyManager.save("my_key", "sk-test")

            repo.deleteCredentials(credId)

            assertNull(credentialsDao.getById(credId))
            assertTrue(configurationsDao.getAllForCredentials(credId).isEmpty())
            assertNull(apiKeyManager.get("my_key"))
        }

    @Test
    fun `credential save with blank API key skips ApiKeyManager`() =
        runTest {
            val creds =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "my_key",
                )

            val id = repo.saveCredentials(creds, "", null)

            assertTrue(id.value.isNotEmpty())
            assertEquals(1, credentialsDao.getAll().size)
            assertNull(apiKeyManager.get("my_key"))
        }

    @Test
    fun `save credentials can clone an existing stored key into a new alias`() =
        runTest {
            val creds =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "Cloned",
                    provider = ApiProvider.XAI,
                    credentialAlias = "new_alias",
                )
            apiKeyManager.storedValues["existing_alias"] = "stored-key"

            val id = repo.saveCredentials(creds, "", "existing_alias")

            assertTrue(id.value.isNotEmpty())
            assertEquals("stored-key", apiKeyManager.get("new_alias"))
        }

    @Test
    fun `ENC-557 save without a source key preserves the stored key blob`() =
        runTest {
            val credId = ApiCredentialsId("legacy-1")
            credentialsDao.insert(
                ApiCredentialsEntity(
                    id = credId,
                    displayName = "Legacy",
                    provider = ApiProvider.OPENAI,
                    baseUrl = "https://api.openai.com/v1",
                    credentialAlias = "legacy-alias",
                    encryptedApiKey = byteArrayOf(9, 9, 9),
                ),
            )

            repo.saveCredentials(
                ApiCredentials(
                    id = credId,
                    displayName = "Legacy",
                    provider = ApiProvider.OPENAI,
                    baseUrl = "https://api.openai.com/v1",
                    credentialAlias = "legacy-alias",
                ),
                apiKey = "",
            )

            val stored = credentialsDao.getById(credId)!!
            assertEquals("legacy-alias", stored.credentialAlias)
            assertEquals(1, stored.pendingSync)
        }

    @Test
    fun `ENC-1172 vaulted save over a legacy row clears the blob and writes no key under the vaulted alias`() =
        runTest {
            val credId = ApiCredentialsId("legacy-1")
            credentialsDao.insert(
                ApiCredentialsEntity(
                    id = credId,
                    displayName = "Legacy",
                    provider = ApiProvider.OPENAI,
                    baseUrl = "https://api.openai.com/v1",
                    credentialAlias = "legacy-alias",
                    encryptedApiKey = byteArrayOf(9, 9, 9),
                ),
            )
            val legacyKey = "sk-device-old"
            apiKeyManager.save("legacy-alias", legacyKey)

            repo.saveCredentials(
                ApiCredentials(
                    id = credId,
                    displayName = "Legacy",
                    provider = ApiProvider.OPENAI,
                    baseUrl = "https://api.openai.com/v1",
                    credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                    encryptedApiKey = null,
                ),
                apiKey = "",
            )

            val stored = credentialsDao.getById(credId)!!
            assertEquals(ByokVaultCredentialMarker.aliasFor("cred-1"), stored.credentialAlias)
            assertNull(stored.encryptedApiKey)
            // The repository writes no key under the vaulted alias and
            // no longer deletes the old alias key: enroll owns that
            // delete (covered by the use-case tests).
            assertEquals(legacyKey, apiKeyManager.get("legacy-alias"))
            assertNull(apiKeyManager.get(ByokVaultCredentialMarker.aliasFor("cred-1")))
        }

    @Test
    fun `ENC-356 locked save with a fresh key fails closed and writes no row`() =
        runTest {
            cryptoManager.hasCachedKeyValue = false
            cryptoManager.cachedDekValue = null

            assertThrows<IllegalStateException> {
                repo.saveCredentials(
                    ApiCredentials(
                        id = ApiCredentialsId(""),
                        displayName = "Locked",
                        provider = ApiProvider.OPENAI,
                        baseUrl = "https://api.openai.com/v1",
                        credentialAlias = "locked-alias",
                    ),
                    apiKey = "sk-locked",
                )
            }
            assertTrue(credentialsDao.getAll().isEmpty())
        }

    @Test
    fun `ENC-557 find matching credentials resolves identity alias`() =
        runTest {
            val credId = ApiCredentialsId("11")
            credentialsDao.insert(
                ApiCredentialsEntity(
                    id = credId,
                    displayName = "Existing xAI",
                    provider = ApiProvider.XAI,
                    baseUrl = ApiProvider.XAI.defaultBaseUrl(),
                    credentialAlias = "existing-xai",
                ),
            )

            val result =
                repo.findMatchingCredentials(
                    provider = ApiProvider.XAI,
                    baseUrl = null,
                    identityAlias = "existing-xai",
                )

            assertEquals(credId, result?.id)
            assertEquals("existing-xai", result?.credentialAlias)
        }

    @Test
    fun `ENC-557 find matching credentials normalizes blank baseUrl and rejects mismatches`() =
        runTest {
            val credId = ApiCredentialsId("22")
            val provider = ApiProvider.XAI
            credentialsDao.insert(
                ApiCredentialsEntity(
                    id = credId,
                    displayName = "Existing xAI blank baseUrl",
                    provider = provider,
                    baseUrl = provider.defaultBaseUrl(),
                    credentialAlias = "existing-xai-blank",
                ),
            )

            val result =
                repo.findMatchingCredentials(
                    provider = provider,
                    baseUrl = "  ",
                    identityAlias = "existing-xai-blank",
                )

            assertEquals(credId, result?.id)
            assertNull(
                repo.findMatchingCredentials(
                    provider = provider,
                    baseUrl = null,
                    identityAlias = "different-alias",
                ),
            )
            assertNull(
                repo.findMatchingCredentials(
                    provider = ApiProvider.OPENAI,
                    baseUrl = null,
                    identityAlias = "existing-xai-blank",
                ),
            )
        }

    @Test
    fun `save credentials inserts a new row when id is empty`() =
        runTest {
            val creds =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "xAI Existing",
                    provider = ApiProvider.XAI,
                    baseUrl = "https://api.x.ai/v1",
                    credentialAlias = "xai-existing-2",
                )

            val id = repo.saveCredentials(creds, "xai-key")

            val stored = credentialsDao.getAll()
            assertEquals(1, stored.size)
            assertEquals(id, stored.single().id)
            assertEquals("xai-key", apiKeyManager.get("xai-existing-2"))
        }

    @Test
    fun `save credentials with existing id fails fast when row is missing`() =
        runTest {
            val credId = ApiCredentialsId("5")
            val creds =
                ApiCredentials(
                    id = credId,
                    displayName = "Edited",
                    provider = ApiProvider.XAI,
                    baseUrl = "https://api.x.ai/v1",
                    credentialAlias = "xai-edited",
                )

            assertThrows<IllegalArgumentException> {
                repo.saveCredentials(creds, "", null)
            }

            assertTrue(credentialsDao.getAll().isEmpty())
        }

    @Test
    fun `save configuration persists openrouter routing settings`() =
        runTest {
            seedCredentials("9")
            val config =
                ApiModelConfiguration(
                    apiCredentialsId = ApiCredentialsId("9"),
                    modelId = "openai/gpt-5.2",
                    displayName = "Router preset",
                    openRouterRouting =
                        OpenRouterRoutingConfiguration(
                            providerSort = OpenRouterProviderSort.PRICE,
                            allowFallbacks = false,
                            requireParameters = true,
                            dataCollectionPolicy = OpenRouterDataCollectionPolicy.ALLOW,
                            zeroDataRetention = true,
                        ),
                )

            val id = repo.saveConfiguration(config)

            // Verify the id is a non-empty string (UUID)
            assertTrue(id.value.isNotEmpty())
            val stored = configurationsDao.getById(id)!!
            assertEquals("price", stored.openRouterProviderSort)
            assertEquals(false, stored.openRouterAllowFallbacks)
            assertEquals(true, stored.openRouterRequireParameters)
            assertEquals("allow", stored.openRouterDataCollectionPolicy)
            assertEquals(true, stored.openRouterZeroDataRetention)
        }

    @Test
    fun `saveCredentials calls triggerSync once`() =
        runTest {
            val creds =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "key1",
                )

            repo.saveCredentials(creds, "sk-test")

            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `saveConfiguration calls triggerSync once`() =
        runTest {
            seedCredentials("9")
            val config =
                ApiModelConfiguration(
                    apiCredentialsId = ApiCredentialsId("9"),
                    modelId = "gpt-4o",
                    displayName = "Fast",
                )

            repo.saveConfiguration(config)

            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `deleteCredentials calls triggerSync once`() =
        runTest {
            val credId = ApiCredentialsId("1")
            credentialsDao.insert(
                ApiCredentialsEntity(
                    id = credId,
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "my_key",
                ),
            )

            repo.deleteCredentials(credId)

            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `saveCredentials releases deleted identity locks before insert`() =
        runTest {
            // A soft-deleted row still holds the unique credential_alias index;
            // saving a fresh row with the same alias must release that lock first.
            val deletedId = ApiCredentialsId("old-1")
            credentialsDao.insert(
                ApiCredentialsEntity(
                    id = deletedId,
                    displayName = "Old",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "openai",
                ),
            )
            credentialsDao.softDeleteById(deletedId)

            val creds =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "My OpenAI",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "openai",
                )

            val id = repo.saveCredentials(creds, "sk-openai")

            assertEquals("openai", credentialsDao.getById(id)?.credentialAlias)
            val allAliases = credentialsDao.getAllCredentialAliases()
            assertTrue(allAliases.contains("deleted-old-1-openai"))
            assertTrue(allAliases.contains("openai"))
        }

    @Test
    fun `deleteConfiguration calls triggerSync once`() =
        runTest {
            seedCredentials("9")
            val configId =
                repo.saveConfiguration(
                    ApiModelConfiguration(
                        apiCredentialsId = ApiCredentialsId("9"),
                        modelId = "gpt-4o",
                        displayName = "Fast",
                    ),
                )

            val triggersBefore = syncTrigger.triggerCalls
            repo.deleteConfiguration(configId)

            assertNull(configurationsDao.getById(configId))
            assertEquals(triggersBefore + 1, syncTrigger.triggerCalls)
        }

    @Test
    fun `SCN-REPO-002 saveConfiguration With Model Fields`() =
        runTest {
            seedCredentials("9")
            val config =
                ApiModelConfiguration(
                    apiCredentialsId = ApiCredentialsId("9"),
                    modelId = "gpt-4o",
                    isMultimodal = true,
                    displayName = "Fast",
                    maxTokens = 4096,
                    contextWindow = 128000,
                )

            val id = repo.saveConfiguration(config)

            val stored = configurationsDao.getById(id)!!
            assertEquals("gpt-4o", stored.modelId)
            assertTrue(stored.isMultimodal)
            assertEquals(1, stored.pendingSync)
        }

    @Test
    fun `SCN-REPO-004 credential entity carries no key-derived signature`() =
        runTest {
            assertTrue(
                ApiCredentialsEntity::class.members.none { it.name == "apiKeySignature" },
            )

            val creds =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    baseUrl = "https://api.openai.com/v1",
                    credentialAlias = "my_key",
                )

            val id = repo.saveCredentials(creds, "sk-test")

            assertEquals(
                id,
                repo.findMatchingCredentials(
                    provider = ApiProvider.OPENAI,
                    baseUrl = "https://api.openai.com/v1",
                    identityAlias = "my_key",
                )?.id,
            )
        }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-PERSIST-001")
    fun scnPersist001_apiModelRepositoryMapsPreferredProviderToAndFromDatabase() =
        runTest {
            seedCredentials("9")
            val config =
                ApiModelConfiguration(
                    apiCredentialsId = ApiCredentialsId("9"),
                    modelId = "openai/gpt-5.2",
                    displayName = "Router preset",
                    openRouterRouting =
                        OpenRouterRoutingConfiguration(
                            preferredProvider = "together",
                        ),
                )

            val configId = repo.saveConfiguration(config)

            val storedConfigs = configurationsDao.getAllForCredentials(ApiCredentialsId("9"))
            assertEquals(1, storedConfigs.size)
            assertEquals("together", storedConfigs.first().openRouterPreferredProvider)

            val retrieved = repo.getConfigurationById(configId)
            assertEquals("together", retrieved?.openRouterRouting?.preferredProvider)
        }

    private class LockedLocalDataEncryptionService : LocalDataEncryptionService {
        override fun encryptString(plaintext: String): String = throw IllegalStateException("Encryption session locked")

        override fun decryptString(stored: String): String = throw IllegalStateException("Encryption session locked")

        override fun isEncrypted(stored: String): Boolean = false

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = throw IllegalStateException("Encryption session locked")

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String = throw IllegalStateException("Encryption session locked")
    }

    @Test
    fun `vault marker draft alias is preserved for a new asset sharing a vaulted credential`() =
        runTest {
            val useCase =
                SaveApiProviderDraftUseCase(
                    saveApiCredentialsUseCase = SaveApiCredentialsUseCaseImpl(repo),
                    saveApiModelConfigurationUseCase = SaveApiModelConfigurationUseCaseImpl(repo),
                    getApiModelAssetsUseCase = GetApiModelAssetsUseCaseImpl(repo),
                    apiModelRepository = repo,
                )

            val result =
                useCase(
                    ApiProviderDraft(
                        displayName = "Shared",
                        provider = ApiProvider.OPENAI,
                        baseUrl = null,
                        credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-9"),
                        apiKey = "",
                    ),
                ).getOrThrow()

            val saved = result.persistedAsset.credentials
            assertEquals("vaulted:cred-9", saved.credentialAlias)
            assertNull(saved.encryptedApiKey)
            assertTrue(saved.isByokVaulted)
            assertNull(result.linkedExistingAssetDisplayName)
            assertTrue(result.createdPreset != null)
        }
}

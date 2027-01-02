package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ByokVaultCredentialUseCasesTest {
    @Test
    fun `enroll saves a metadata-only local row with no key material`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            val result = useCase(ApiProvider.OPENAI, "Main", "sk-test")

            assertEquals("cred-1", result.id)
            assertEquals(
                listOf(Triple(ApiProvider.OPENAI, "Main", "sk-test")),
                vaultPort.enrollCalls,
            )
            val saved = repository.saveCredentialsCalls.single()
            assertEquals("", saved.apiKey)
            assertEquals(
                ByokVaultCredentialMarker.aliasFor("cred-1"),
                saved.credentials.credentialAlias,
            )
            assertNull(saved.credentials.encryptedApiKey)
        }

    @Test
    fun `enroll strips a typed responses suffix and overrides the mode`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            useCase(
                provider = ApiProvider.OPENAI,
                label = "Main",
                apiKey = "sk-test",
                baseUrl = "https://proxy.example.test/v1/responses",
                openaiApiMode = OpenAiApiMode.CHAT_COMPLETIONS,
            )

            assertEquals(listOf("https://proxy.example.test/v1"), vaultPort.enrollBaseUrlCalls)
            assertEquals(listOf(OpenAiApiMode.RESPONSES), vaultPort.enrollModeCalls)
            val saved = repository.saveCredentialsCalls.single()
            assertEquals("https://proxy.example.test/v1", saved.credentials.baseUrl)
            assertEquals(OpenAiApiMode.RESPONSES, saved.credentials.openaiApiMode)
        }

    @Test
    fun `enroll forwards baseUrl and mode for openai and stores them locally`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            useCase(
                provider = ApiProvider.OPENAI,
                label = "Main",
                apiKey = "sk-test",
                baseUrl = "https://proxy.example.test/v1",
                openaiApiMode = OpenAiApiMode.CHAT_COMPLETIONS,
            )

            assertEquals(listOf("https://proxy.example.test/v1"), vaultPort.enrollBaseUrlCalls)
            assertEquals(listOf(OpenAiApiMode.CHAT_COMPLETIONS), vaultPort.enrollModeCalls)
            val saved = repository.saveCredentialsCalls.single()
            assertEquals("https://proxy.example.test/v1", saved.credentials.baseUrl)
            assertEquals(OpenAiApiMode.CHAT_COMPLETIONS, saved.credentials.openaiApiMode)
        }

    @Test
    fun `enroll drops baseUrl for google before the server call`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            useCase(
                provider = ApiProvider.GOOGLE,
                label = "Main",
                apiKey = "sk-test",
                baseUrl = "https://proxy.example.test/v1",
                openaiApiMode = OpenAiApiMode.RESPONSES,
            )

            assertEquals(listOf<String?>(null), vaultPort.enrollBaseUrlCalls)
            assertEquals(listOf<OpenAiApiMode?>(null), vaultPort.enrollModeCalls)
            val saved = repository.saveCredentialsCalls.single()
            assertEquals(ApiProvider.GOOGLE.defaultBaseUrl(), saved.credentials.baseUrl)
        }

    @Test
    fun `enroll drops mode for anthropic but keeps baseUrl`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            useCase(
                provider = ApiProvider.ANTHROPIC,
                label = "Main",
                apiKey = "sk-test",
                baseUrl = "https://proxy.example.test/v1",
                openaiApiMode = OpenAiApiMode.CHAT_COMPLETIONS,
            )

            assertEquals(listOf("https://proxy.example.test/v1"), vaultPort.enrollBaseUrlCalls)
            assertEquals(listOf<OpenAiApiMode?>(null), vaultPort.enrollModeCalls)
            val saved = repository.saveCredentialsCalls.single()
            assertEquals("https://proxy.example.test/v1", saved.credentials.baseUrl)
            assertNull(saved.credentials.openaiApiMode)
        }

    @Test
    fun `enroll persistence failure after a successful enroll throws VaultEnrollPersistenceException`() =
        runTest {
            val repository = FakeApiModelPort()
            val failure = IllegalStateException("db boom")
            repository.saveCredentialsFailure = failure
            val vaultPort = FakeByokVaultPort()
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            val thrown = runCatching { useCase(ApiProvider.OPENAI, "Main", "sk-test") }.exceptionOrNull()

            assertTrue(thrown is VaultEnrollPersistenceException, "$thrown")
            assertEquals(failure, (thrown as VaultEnrollPersistenceException).persistenceCause)
            assertEquals(failure, thrown.cause)
            assertEquals(1, vaultPort.enrollCalls.size)
        }

    @Test
    fun `delete removes only the server credential and never touches local rows`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            repository.saveCredentials(vaultedLocalRow(), "")
            val useCase = DeleteByokVaultCredentialUseCaseImpl(vaultPort)

            useCase("cred-1")

            assertEquals(listOf("cred-1"), vaultPort.deleteCalls)
            assertTrue(repository.deleteCredentialsCalls.isEmpty())
            assertEquals(listOf("local-9"), repository.getAllCredentials().map { it.id.value })
        }

    @Test
    fun `enroll rejects a provider without vault proxy chat before any server call`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            val thrown = runCatching { useCase(ApiProvider.FAL, "Main", "sk-fal") }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "$thrown")
            assertTrue(
                thrown?.message.orEmpty().contains("vault proxy chat is not supported"),
                thrown?.message,
            )
            assertTrue(vaultPort.enrollCalls.isEmpty())
        }

    @Test
    fun `enroll rejects a blank key over a row that already holds a device key blob`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val existing =
                ApiCredentials(
                    id = ApiCredentialsId("local-9"),
                    displayName = "Main",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "api-local-9",
                    encryptedApiKey = byteArrayOf(1, 2, 3),
                )
            repository.saveCredentials(existing, "sk-device")
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            val thrown =
                runCatching {
                    useCase(ApiProvider.OPENAI, "Main", "", existingCredentialsId = ApiCredentialsId("local-9"))
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "$thrown")
            assertTrue(
                thrown?.message.orEmpty().contains("already holds a device API key"),
                thrown?.message,
            )
            assertTrue(vaultPort.enrollCalls.isEmpty())
        }

    @Test
    fun `enroll rejects a blank key over a row whose alias resolves a keystore key`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val keyProvider = FakeApiKeyProvider()
            val existing =
                ApiCredentials(
                    id = ApiCredentialsId("local-9"),
                    displayName = "Main",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "api-local-9",
                    encryptedApiKey = null,
                )
            repository.saveCredentials(existing, "")
            keyProvider.saveApiKey("api-local-9", "sk-keystore")
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, keyProvider)

            val thrown =
                runCatching {
                    useCase(ApiProvider.OPENAI, "Main", "", existingCredentialsId = ApiCredentialsId("local-9"))
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "$thrown")
            assertTrue(vaultPort.enrollCalls.isEmpty())
            // Presence check only: the device key is never read back.
            assertEquals(listOf("api-local-9"), keyProvider.hasApiKeyCalls)
            assertTrue(keyProvider.getApiKeyCalls.isEmpty())
        }

    @Test
    fun `enroll migrates a typed key over a legacy row and clears the old alias key`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val keyProvider = FakeApiKeyProvider()
            val existing =
                ApiCredentials(
                    id = ApiCredentialsId("local-9"),
                    displayName = "Main",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "api-local-9",
                    encryptedApiKey = byteArrayOf(1, 2, 3),
                )
            repository.saveCredentials(existing, "sk-device")
            keyProvider.saveApiKey("api-local-9", "sk-device")
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, keyProvider)

            val result =
                useCase(ApiProvider.OPENAI, "Main", "sk-new", existingCredentialsId = ApiCredentialsId("local-9"))

            assertEquals("cred-1", result.id)
            assertEquals(listOf(Triple(ApiProvider.OPENAI, "Main", "sk-new")), vaultPort.enrollCalls)
            val saved = repository.saveCredentialsCalls.last()
            assertEquals(ApiCredentialsId("local-9"), saved.credentials.id)
            assertEquals(
                ByokVaultCredentialMarker.aliasFor("cred-1"),
                saved.credentials.credentialAlias,
            )
            assertNull(saved.credentials.encryptedApiKey)
            assertEquals(listOf("api-local-9"), keyProvider.deleteApiKeyCalls)
            assertNull(keyProvider.getApiKey("api-local-9"))
        }

    @Test
    fun `enroll migrates a typed key over a keystore-only legacy row`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val keyProvider = FakeApiKeyProvider()
            val existing =
                ApiCredentials(
                    id = ApiCredentialsId("local-9"),
                    displayName = "Main",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "api-local-9",
                    encryptedApiKey = null,
                )
            repository.saveCredentials(existing, "")
            keyProvider.saveApiKey("api-local-9", "sk-device")
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, keyProvider)

            useCase(ApiProvider.OPENAI, "Main", "sk-new", existingCredentialsId = ApiCredentialsId("local-9"))

            assertEquals(1, vaultPort.enrollCalls.size)
            assertEquals(listOf("api-local-9"), keyProvider.deleteApiKeyCalls)
            assertNull(keyProvider.getApiKey("api-local-9"))
        }

    @Test
    fun `enroll clears the legacy key even when the legacy alias equals the vaulted alias`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val keyProvider = FakeApiKeyProvider()
            val vaultedAlias = ByokVaultCredentialMarker.aliasFor("cred-1")
            val existing =
                ApiCredentials(
                    id = ApiCredentialsId("local-9"),
                    displayName = "Main",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = vaultedAlias,
                    encryptedApiKey = byteArrayOf(1, 2, 3),
                )
            repository.saveCredentials(existing, "")
            keyProvider.saveApiKey(vaultedAlias, "[REDACTED]")
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, keyProvider)

            useCase(ApiProvider.OPENAI, "Main", "sk-new", existingCredentialsId = ApiCredentialsId("local-9"))

            assertEquals(listOf(vaultedAlias), keyProvider.deleteApiKeyCalls)
            assertNull(keyProvider.getApiKey(vaultedAlias))
        }

    @Test
    fun `enroll legacy clear failure throws VaultLegacyKeyClearException`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val keyProvider = FakeApiKeyProvider()
            val existing =
                ApiCredentials(
                    id = ApiCredentialsId("local-9"),
                    displayName = "Main",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "api-local-9",
                    encryptedApiKey = byteArrayOf(1, 2, 3),
                )
            repository.saveCredentials(existing, "")
            val failure = IllegalStateException("keystore boom")
            keyProvider.deleteApiKeyFailure = failure
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, keyProvider)

            val thrown =
                runCatching {
                    useCase(ApiProvider.OPENAI, "Main", "sk-new", existingCredentialsId = ApiCredentialsId("local-9"))
                }.exceptionOrNull()

            assertTrue(thrown is VaultLegacyKeyClearException, "$thrown")
            assertEquals(failure, (thrown as VaultLegacyKeyClearException).clearCause)
            assertEquals(1, vaultPort.enrollCalls.size)
            assertEquals(
                ByokVaultCredentialMarker.aliasFor("cred-1"),
                repository.saveCredentialsCalls
                    .last()
                    .credentials.credentialAlias,
            )
        }

    @Test
    fun `enroll retry clears the previous alias when the row was already repointed`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val keyProvider = FakeApiKeyProvider()
            // First attempt already repointed the row and failed the
            // legacy clear: the stored row is vaulted with a null blob,
            // so no legacy alias derives from it anymore.
            repository.saveCredentials(vaultedLocalRow(), "")
            keyProvider.saveApiKey("api-local-9", "sk-device")
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, keyProvider)

            useCase(
                ApiProvider.OPENAI,
                "Main",
                "sk-new",
                existingCredentialsId = ApiCredentialsId("local-9"),
                previousCredentialAlias = "api-local-9",
            )

            assertEquals(listOf("api-local-9"), keyProvider.deleteApiKeyCalls)
            assertNull(keyProvider.getApiKey("api-local-9"))
        }

    @Test
    fun `enroll retry after a legacy clear failure clears the old alias`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val keyProvider = FakeApiKeyProvider()
            val existing =
                ApiCredentials(
                    id = ApiCredentialsId("local-9"),
                    displayName = "Main",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "api-local-9",
                    encryptedApiKey = byteArrayOf(1, 2, 3),
                )
            repository.saveCredentials(existing, "")
            keyProvider.saveApiKey("api-local-9", "sk-device")
            keyProvider.deleteApiKeyFailure = IllegalStateException("keystore boom")
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, keyProvider)

            val thrown =
                runCatching {
                    useCase(
                        ApiProvider.OPENAI,
                        "Main",
                        "sk-new",
                        existingCredentialsId = ApiCredentialsId("local-9"),
                        previousCredentialAlias = "api-local-9",
                    )
                }.exceptionOrNull()

            assertTrue(thrown is VaultLegacyKeyClearException, "$thrown")
            assertEquals("sk-device", keyProvider.getApiKey("api-local-9"))

            keyProvider.deleteApiKeyFailure = null
            useCase(
                ApiProvider.OPENAI,
                "Main",
                "sk-new",
                existingCredentialsId = ApiCredentialsId("local-9"),
                previousCredentialAlias = "api-local-9",
            )

            assertEquals(listOf("api-local-9", "api-local-9"), keyProvider.deleteApiKeyCalls)
            assertNull(keyProvider.getApiKey("api-local-9"))
        }

    @Test
    fun `enroll allows rotation onto an existing vaulted row`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort(enrolled = vaultPortCredential("cred-2"))
            repository.saveCredentials(vaultedLocalRow(), "")
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            useCase(ApiProvider.OPENAI, "Main", "sk-new", existingCredentialsId = ApiCredentialsId("local-9"))

            val saved = repository.saveCredentialsCalls.last()
            assertEquals(
                ByokVaultCredentialMarker.aliasFor("cred-2"),
                saved.credentials.credentialAlias,
            )
        }

    @Test
    fun `rotation enrolls with supersedes old vault id and legacy row enrolls with null`() =
        runTest {
            // Vault rotation: existing row is vaulted:cred-1.
            val vaultRepository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort(enrolled = vaultPortCredential("cred-2"))
            vaultRepository.saveCredentials(vaultedLocalRow(), "")
            val vaultUseCase =
                EnrollByokVaultCredentialUseCaseImpl(vaultPort, vaultRepository, FakeApiKeyProvider())

            vaultUseCase(
                ApiProvider.OPENAI,
                "Main",
                "sk-new",
                existingCredentialsId = ApiCredentialsId("local-9"),
            )

            assertEquals(listOf("cred-1"), vaultPort.enrollSupersedesCalls)

            // Legacy row: device alias, no vault id to supersede.
            val legacyRepository = FakeApiModelPort()
            val legacyPort = FakeByokVaultPort()
            val legacyKeyProvider = FakeApiKeyProvider()
            val legacy =
                ApiCredentials(
                    id = ApiCredentialsId("local-9"),
                    displayName = "Main",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "api-local-9",
                    encryptedApiKey = byteArrayOf(1, 2, 3),
                )
            legacyRepository.saveCredentials(legacy, "sk-device")
            legacyKeyProvider.saveApiKey("api-local-9", "sk-device")
            val legacyUseCase =
                EnrollByokVaultCredentialUseCaseImpl(legacyPort, legacyRepository, legacyKeyProvider)

            legacyUseCase(
                ApiProvider.OPENAI,
                "Main",
                "sk-new",
                existingCredentialsId = ApiCredentialsId("local-9"),
            )

            assertEquals(listOf<String?>(null), legacyPort.enrollSupersedesCalls)
        }

    @Test
    fun `rotation does not supersede a vault credential shared with another row`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort(enrolled = vaultPortCredential("cred-2"))
            repository.saveCredentials(vaultedLocalRow(), "")
            repository.saveCredentials(
                ApiCredentials(
                    id = ApiCredentialsId("local-10"),
                    displayName = "Main copy",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                    encryptedApiKey = null,
                ),
                "",
            )
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider())

            useCase(ApiProvider.OPENAI, "Main", "sk-new", existingCredentialsId = ApiCredentialsId("local-9"))

            assertEquals(listOf<String?>(null), vaultPort.enrollSupersedesCalls)
        }

    @Test
    fun `delete treats a server 404 credential_not_found as success`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort =
                FakeByokVaultPort().apply {
                    deleteFailure = ProvidedInferenceException.Upstream(404, "credential_not_found")
                }
            repository.saveCredentials(vaultedLocalRow(), "")
            val useCase = DeleteByokVaultCredentialUseCaseImpl(vaultPort)

            useCase("cred-1")

            assertEquals(listOf("cred-1"), vaultPort.deleteCalls)
            assertTrue(repository.deleteCredentialsCalls.isEmpty())
            assertEquals(listOf("local-9"), repository.getAllCredentials().map { it.id.value })
        }

    @Test
    fun `delete surfaces a server 500 and keeps the local row`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort =
                FakeByokVaultPort().apply {
                    deleteFailure = ProvidedInferenceException.Upstream(500, "upstream_error")
                }
            repository.saveCredentials(vaultedLocalRow(), "")
            val useCase = DeleteByokVaultCredentialUseCaseImpl(vaultPort)

            val thrown = runCatching { useCase("cred-1") }.exceptionOrNull()

            assertTrue(thrown is ProvidedInferenceException.Upstream, "$thrown")
            assertTrue(repository.deleteCredentialsCalls.isEmpty())
            assertEquals(listOf("local-9"), repository.getAllCredentials().map { it.id.value })
        }

    private fun vaultedLocalRow() =
        ApiCredentials(
            id = ApiCredentialsId("local-9"),
            displayName = "Main",
            provider = ApiProvider.OPENAI,
            credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
            encryptedApiKey = null,
        )

    private fun vaultPortCredential(id: String) =
        ByokVaultCredential(
            id = id,
            provider = ApiProvider.OPENAI,
            label = "Main",
            createdAtMs = 42L,
        )
}

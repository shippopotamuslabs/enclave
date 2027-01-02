package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UpdateByokVaultCredentialUseCaseTest {
    private fun repositoryWith(
        provider: ApiProvider = ApiProvider.OPENAI,
        baseUrl: String? = "https://proxy.example.test/v1",
        openaiApiMode: OpenAiApiMode? = OpenAiApiMode.CHAT_COMPLETIONS,
    ) =
        FakeApiModelPort().apply {
            seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("local-9"),
                        displayName = "Old",
                        provider = provider,
                        baseUrl = baseUrl,
                        credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-9"),
                        encryptedApiKey = null,
                        openaiApiMode = openaiApiMode,
                    ),
                ),
            )
        }

    @Test
    fun `update sends label baseUrl and mode and persists them locally`() =
        runTest {
            val vaultPort = FakeByokVaultPort()
            val repository = repositoryWith()
            val useCase = UpdateByokVaultCredentialUseCaseImpl(vaultPort, repository)

            val metadata =
                useCase(
                    ApiCredentialsId("local-9"),
                    provider = ApiProvider.OPENAI,
                    label = "New",
                    baseUrl = "https://other.example.test/v1",
                    openaiApiMode = OpenAiApiMode.RESPONSES,
                )

            assertEquals("cred-9", metadata.id)
            val call = vaultPort.updateCalls.single()
            assertEquals("cred-9", call.vaultCredentialId)
            assertEquals("New", call.label)
            assertEquals("https://other.example.test/v1", call.baseUrl)
            assertEquals(OpenAiApiMode.RESPONSES, call.openaiApiMode)
            val stored = repository.getCredentialsById(ApiCredentialsId("local-9"))
            assertEquals("New", stored?.displayName)
            assertEquals("https://other.example.test/v1", stored?.baseUrl)
            assertEquals(OpenAiApiMode.RESPONSES, stored?.openaiApiMode)
        }

    @Test
    fun `clearing the base URL sends null and stores null`() =
        runTest {
            val vaultPort = FakeByokVaultPort()
            val repository = repositoryWith()
            val useCase = UpdateByokVaultCredentialUseCaseImpl(vaultPort, repository)

            useCase(
                ApiCredentialsId("local-9"),
                provider = ApiProvider.OPENAI,
                label = "Main",
                baseUrl = null,
                openaiApiMode = OpenAiApiMode.CHAT_COMPLETIONS,
            )

            assertNull(vaultPort.updateCalls.single().baseUrl)
            assertNull(repository.getCredentialsById(ApiCredentialsId("local-9"))?.baseUrl)
        }

    @Test
    fun `google update drops baseUrl and mode`() =
        runTest {
            val vaultPort = FakeByokVaultPort()
            val repository =
                repositoryWith(
                    provider = ApiProvider.GOOGLE,
                    baseUrl = "https://generativelanguage.googleapis.com",
                    openaiApiMode = null,
                )
            val useCase = UpdateByokVaultCredentialUseCaseImpl(vaultPort, repository)

            useCase(
                ApiCredentialsId("local-9"),
                provider = ApiProvider.GOOGLE,
                label = "Main",
                baseUrl = "https://proxy.example.test/v1",
                openaiApiMode = OpenAiApiMode.RESPONSES,
            )

            val call = vaultPort.updateCalls.single()
            assertEquals(ApiProvider.GOOGLE, call.provider)
            assertNull(call.baseUrl)
            assertNull(call.openaiApiMode)
            assertEquals(
                "https://generativelanguage.googleapis.com",
                repository.getCredentialsById(ApiCredentialsId("local-9"))?.baseUrl,
            )
        }

    @Test
    fun `anthropic update keeps baseUrl and drops mode`() =
        runTest {
            val vaultPort = FakeByokVaultPort()
            val repository = repositoryWith(provider = ApiProvider.ANTHROPIC, openaiApiMode = null)
            val useCase = UpdateByokVaultCredentialUseCaseImpl(vaultPort, repository)

            useCase(
                ApiCredentialsId("local-9"),
                provider = ApiProvider.ANTHROPIC,
                label = "Main",
                baseUrl = "https://proxy.example.test/v1",
                openaiApiMode = OpenAiApiMode.RESPONSES,
            )

            val call = vaultPort.updateCalls.single()
            assertEquals("https://proxy.example.test/v1", call.baseUrl)
            assertNull(call.openaiApiMode)
        }

    @Test
    fun `provider switch with a blank key is rejected before any server call`() =
        runTest {
            val vaultPort = FakeByokVaultPort()
            val repository = repositoryWith()
            val useCase = UpdateByokVaultCredentialUseCaseImpl(vaultPort, repository)

            var thrown: Throwable? = null
            try {
                useCase(
                    ApiCredentialsId("local-9"),
                    provider = ApiProvider.ANTHROPIC,
                    label = "Main",
                    baseUrl = "https://proxy.example.test/v1",
                    openaiApiMode = OpenAiApiMode.RESPONSES,
                )
            } catch (e: InferenceModelNotConfiguredException) {
                thrown = e
            }
            assertTrue(thrown != null)

            assertTrue(vaultPort.updateCalls.isEmpty())
            val stored = repository.getCredentialsById(ApiCredentialsId("local-9"))
            assertEquals("Old", stored?.displayName)
            assertEquals("https://proxy.example.test/v1", stored?.baseUrl)
            assertEquals(OpenAiApiMode.CHAT_COMPLETIONS, stored?.openaiApiMode)
        }

    @Test
    fun `typed responses suffix strips and selects responses at save`() =
        runTest {
            val vaultPort = FakeByokVaultPort()
            val repository = repositoryWith()
            val useCase = UpdateByokVaultCredentialUseCaseImpl(vaultPort, repository)

            useCase(
                ApiCredentialsId("local-9"),
                provider = ApiProvider.OPENAI,
                label = "Main",
                baseUrl = "https://proxy.example.test/v1/responses",
                openaiApiMode = OpenAiApiMode.CHAT_COMPLETIONS,
            )

            val call = vaultPort.updateCalls.single()
            assertEquals("https://proxy.example.test/v1", call.baseUrl)
            assertEquals(OpenAiApiMode.RESPONSES, call.openaiApiMode)
            val stored = repository.getCredentialsById(ApiCredentialsId("local-9"))
            assertEquals("https://proxy.example.test/v1", stored?.baseUrl)
            assertEquals(OpenAiApiMode.RESPONSES, stored?.openaiApiMode)
        }
}

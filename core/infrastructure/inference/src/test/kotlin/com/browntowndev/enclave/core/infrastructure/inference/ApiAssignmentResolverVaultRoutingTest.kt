package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1159/ENC-1165/ENC-1504 routing decisions at the assignment seam:
 * vaulted → Vaulted (gateway proxy, every chat provider including the
 * native-format Anthropic/Google), device-key → Mismatch (direct chat
 * is gone), no-key → Mismatch, vaulted media-only provider → Mismatch.
 */
class ApiAssignmentResolverVaultRoutingTest {
    private suspend fun resolverWith(
        creds: ApiCredentials,
        deviceKey: String?,
    ): Pair<ApiAssignmentResolver, ApiModelConfigurationId> {
        val repository = FakeApiModelPort()
        repository.saveCredentials(creds, deviceKey ?: "")
        val config =
            ApiModelConfiguration(
                id = ApiModelConfigurationId("cfg-1"),
                apiCredentialsId = creds.id,
                modelId = "gpt-5",
                displayName = "GPT-5",
            )
        val configId = repository.saveConfiguration(config)
        val resolver =
            ApiAssignmentResolver(
                apiModelRepository = repository,
                telemetry = FakeTelemetry(),
            )
        return resolver to configId
    }

    private fun creds(
        alias: String,
        provider: ApiProvider = ApiProvider.OPENAI,
        encryptedKey: ByteArray? = null,
    ) = ApiCredentials(
        id = ApiCredentialsId("creds-1"),
        displayName = "Main",
        provider = provider,
        credentialAlias = alias,
        encryptedApiKey = encryptedKey,
    )

    @Test
    fun `vaulted OpenAI-compatible credential resolves Vaulted`() =
        runTest {
            val (resolver, configId) =
                resolverWith(
                    creds(alias = ByokVaultCredentialMarker.aliasFor("cred-42")),
                    deviceKey = null,
                )
            val resolution = resolver.resolve(ModelType.MAIN, configId)
            assertTrue(resolution is ApiAssignmentResolution.Vaulted, "$resolution")
            assertEquals(
                "cred-42",
                (resolution as ApiAssignmentResolution.Vaulted).vaultCredentialId,
            )
        }

    @Test
    fun `device-key credential is a vault-required mismatch (no direct chat)`() =
        runTest {
            val (resolver, configId) =
                resolverWith(
                    creds(alias = "api-creds-1", encryptedKey = byteArrayOf(1)),
                    deviceKey = "sk-device",
                )
            val resolution = resolver.resolve(ModelType.MAIN, configId) as ApiAssignmentResolution.Mismatch
            assertEquals(OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED, resolution.errorType)
            assertTrue(
                resolution.userMessage.contains("must be stored in your BYOK vault"),
                resolution.userMessage,
            )
        }

    @Test
    fun `no device key and no vault marker is a mismatch (signed-out path invents nothing)`() =
        runTest {
            val (resolver, configId) =
                resolverWith(creds(alias = "api-creds-1"), deviceKey = null)
            val resolution = resolver.resolve(ModelType.MAIN, configId)
            assertTrue(resolution is ApiAssignmentResolution.Mismatch, "$resolution")
        }

    @Test
    fun `vaulted Anthropic and Google credentials resolve Vaulted through the gateway`() =
        runTest {
            val (anthropicResolver, anthropicConfigId) =
                resolverWith(
                    creds(
                        alias = ByokVaultCredentialMarker.aliasFor("cred-7"),
                        provider = ApiProvider.ANTHROPIC,
                    ),
                    deviceKey = null,
                )
            val anthropicResolution = anthropicResolver.resolve(ModelType.MAIN, anthropicConfigId)
            assertTrue(anthropicResolution is ApiAssignmentResolution.Vaulted, "$anthropicResolution")
            assertEquals(
                "cred-7",
                (anthropicResolution as ApiAssignmentResolution.Vaulted).vaultCredentialId,
            )

            val (googleResolver, googleConfigId) =
                resolverWith(
                    creds(
                        alias = ByokVaultCredentialMarker.aliasFor("cred-8"),
                        provider = ApiProvider.GOOGLE,
                    ),
                    deviceKey = null,
                )
            val googleResolution = googleResolver.resolve(ModelType.MAIN, googleConfigId)
            assertTrue(googleResolution is ApiAssignmentResolution.Vaulted, "$googleResolution")
        }

    @Test
    fun `vaulted fal credential mismatch carries the dedicated unsupported reason and copy`() =
        runTest {
            val (resolver, configId) =
                resolverWith(
                    creds(
                        alias = ByokVaultCredentialMarker.aliasFor("cred-7"),
                        provider = ApiProvider.FAL,
                    ),
                    deviceKey = null,
                )
            val resolution = resolver.resolve(ModelType.MAIN, configId) as ApiAssignmentResolution.Mismatch

            assertEquals(OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED, resolution.errorType)
            assertNotEquals(OperationErrorType.AUTH_UNAUTHENTICATED, resolution.errorType)
            assertTrue(
                resolution.logMessage.contains("BYOK vault provider unsupported"),
                resolution.logMessage,
            )
            assertTrue(
                resolution.userMessage.contains("cannot be used for chat yet"),
                resolution.userMessage,
            )
        }

    @Test
    fun `vaulted credential resolves Vaulted without any device key`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultCreds = creds(alias = ByokVaultCredentialMarker.aliasFor("cred-42"))
            repository.saveCredentials(vaultCreds, "")
            val config =
                ApiModelConfiguration(
                    id = ApiModelConfigurationId("cfg-1"),
                    apiCredentialsId = vaultCreds.id,
                    modelId = "gpt-5",
                    displayName = "GPT-5",
                )
            val configId = repository.saveConfiguration(config)
            val resolver =
                ApiAssignmentResolver(
                    apiModelRepository = repository,
                    telemetry = FakeTelemetry(),
                )

            val resolution = resolver.resolve(ModelType.MAIN, configId)

            assertTrue(resolution is ApiAssignmentResolution.Vaulted, "$resolution")
        }
}

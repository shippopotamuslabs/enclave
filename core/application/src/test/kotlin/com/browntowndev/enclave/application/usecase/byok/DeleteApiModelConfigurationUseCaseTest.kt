package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** ENC-1045 R1: a disabled replacement default is skipped; the delete fails closed. */
class DeleteApiModelConfigurationUseCaseTest {
    private val targetConfigId = ApiModelConfigurationId("cfg-or-1")
    private val replacementConfigId = ApiModelConfigurationId("cfg-or-2")

    private class Fixture(
        byokEnabledState: ByokEnabledModelsState = ByokEnabledModelsState(),
        localEnabledState: LocalEnabledModelsState = LocalEnabledModelsState(),
    ) {
        val apiModelPort =
            FakeApiModelPort().apply {
                seedCredentials(
                    listOf(
                        ApiCredentials(
                            id = ApiCredentialsId("cred-or"),
                            displayName = "OpenRouter",
                            provider = ApiProvider.OPENROUTER,
                            credentialAlias = "openrouter",
                        ),
                    ),
                )
                seedConfigurations(
                    listOf(
                        ApiModelConfiguration(
                            id = ApiModelConfigurationId("cfg-or-1"),
                            apiCredentialsId = ApiCredentialsId("cred-or"),
                            modelId = "openai/gpt-5",
                            displayName = "One",
                        ),
                        ApiModelConfiguration(
                            id = ApiModelConfigurationId("cfg-or-2"),
                            apiCredentialsId = ApiCredentialsId("cred-or"),
                            modelId = "anthropic/claude-sonnet-4.5",
                            displayName = "Two",
                        ),
                    ),
                )
            }
        val defaultModelPort =
            FakeDefaultModelPort().apply {
                seed(
                    listOf(
                        DefaultModelAssignment(modelType = ModelType.MAIN, apiConfigId = ApiModelConfigurationId("cfg-or-1")),
                    ),
                )
            }
        val useCase =
            DeleteApiModelConfigurationUseCaseImpl(
                apiModelPort,
                defaultModelPort,
                FakeTransactionProvider(),
                FakeByokEnabledModelsPort(byokEnabledState),
                FakeLocalEnabledModelsPort(localEnabledState),
            )
    }

    @Test
    fun `disabled OpenRouter replacement is rejected and nothing is deleted or reassigned`() =
        runTest {
            val fixture =
                Fixture(
                    byokEnabledState = ByokEnabledModelsState(enabledConfigIds = emptySet(), isSeeded = true),
                )

            val result = fixture.useCase(targetConfigId, replacementApiConfigId = replacementConfigId)

            assertTrue(result.isFailure)
            assertEquals(
                targetConfigId,
                fixture.defaultModelPort.getDefault(ModelType.MAIN)?.apiConfigId,
            )
            assertNotNull(fixture.apiModelPort.getConfigurationById(targetConfigId))
        }

    @Test
    fun `enabled OpenRouter replacement is assigned and the config is deleted`() =
        runTest {
            val fixture =
                Fixture(
                    byokEnabledState =
                        ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-2"), isSeeded = true),
                )

            val result = fixture.useCase(targetConfigId, replacementApiConfigId = replacementConfigId)

            assertTrue(result.isSuccess)
            assertEquals(
                replacementConfigId,
                fixture.defaultModelPort.getDefault(ModelType.MAIN)?.apiConfigId,
            )
            assertNull(fixture.apiModelPort.getConfigurationById(targetConfigId))
        }

    @Test
    fun `disabled local replacement is rejected and nothing changes`() =
        runTest {
            val fixture =
                Fixture(
                    localEnabledState = LocalEnabledModelsState(enabledConfigIds = emptySet(), isSeeded = true),
                )

            val result =
                fixture.useCase(
                    targetConfigId,
                    replacementLocalConfigId = LocalModelConfigurationId("loc-1"),
                )

            assertTrue(result.isFailure)
            assertEquals(
                targetConfigId,
                fixture.defaultModelPort.getDefault(ModelType.MAIN)?.apiConfigId,
            )
            assertNotNull(fixture.apiModelPort.getConfigurationById(targetConfigId))
        }
}

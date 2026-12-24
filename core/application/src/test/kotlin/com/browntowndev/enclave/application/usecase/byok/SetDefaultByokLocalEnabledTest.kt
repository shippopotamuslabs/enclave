package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** ENC-1045: SetDefault guard rejects BYOK/local targets disabled in their own sets. */
class SetDefaultByokLocalEnabledTest {
    private val defaultPort = FakeDefaultModelPort()

    private fun apiPort(): FakeApiModelPort =
        FakeApiModelPort().apply {
            seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("cred-or"),
                        displayName = "OpenRouter",
                        provider = ApiProvider.OPENROUTER,
                        credentialAlias = "openrouter",
                    ),
                    ApiCredentials(
                        id = ApiCredentialsId("cred-oai"),
                        displayName = "OpenAI",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = "openai",
                    ),
                ),
            )
            seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-or-1"),
                        apiCredentialsId = ApiCredentialsId("cred-or"),
                        modelId = "openai/gpt-5",
                        displayName = "OR",
                    ),
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-oai-1"),
                        apiCredentialsId = ApiCredentialsId("cred-oai"),
                        modelId = "gpt-4o",
                        displayName = "OAI",
                    ),
                ),
            )
        }

    private fun build(
        byokPort: FakeByokEnabledModelsPort = FakeByokEnabledModelsPort(),
        localPort: FakeLocalEnabledModelsPort = FakeLocalEnabledModelsPort(),
    ): SetDefaultModelUseCaseImpl =
        SetDefaultModelTestFixture(enabledModelsGuard = EnabledModelsGuard(FakeEnabledModelsPort(EnabledModelsState()))).apply {
            defaultModelRepository = defaultPort
            apiModelRepository = apiPort()
            byokEnabledModelsPort = byokPort
            localEnabledModelsPort = localPort
            byokEnabledModelsGuard = ByokEnabledModelsGuard(byokPort)
            localEnabledModelsGuard = LocalEnabledModelsGuard(localPort)
        }.build()

    @Test
    fun `byok seeded disabled OpenRouter config is rejected`() =
        runTest {
            val useCase =
                build(
                    byokPort =
                        FakeByokEnabledModelsPort(
                            ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-2"), isSeeded = true),
                        ),
                )

            val outcome = useCase(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")))

            assertTrue(outcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(defaultPort.getDefault(ModelType.MAIN)?.apiConfigId)
        }

    @Test
    fun `byok unseeded admits any OpenRouter config`() =
        runTest {
            val outcome =
                build()(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }

    @Test
    fun `byok seeded enabled OpenRouter config is admitted`() =
        runTest {
            val useCase =
                build(
                    byokPort =
                        FakeByokEnabledModelsPort(
                            ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-1"), isSeeded = true),
                        ),
                )

            val outcome = useCase(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }

    @Test
    fun `byok seeded set does not gate non-OpenRouter configs`() =
        runTest {
            val useCase =
                build(
                    byokPort =
                        FakeByokEnabledModelsPort(
                            ByokEnabledModelsState(enabledConfigIds = emptySet(), isSeeded = true),
                        ),
                )

            val outcome = useCase(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-oai-1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }

    @Test
    fun `local seeded disabled config is rejected`() =
        runTest {
            val useCase =
                build(
                    localPort =
                        FakeLocalEnabledModelsPort(
                            LocalEnabledModelsState(enabledConfigIds = setOf("loc-2"), isSeeded = true),
                        ),
                )

            val outcome = useCase(ModelType.FAST, DefaultModelTarget.Local(LocalModelConfigurationId("loc-1")))

            assertTrue(outcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(defaultPort.getDefault(ModelType.FAST)?.localConfigId)
        }

    @Test
    fun `local unseeded admits any config`() =
        runTest {
            val outcome =
                build()(ModelType.FAST, DefaultModelTarget.Local(LocalModelConfigurationId("loc-1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }
}

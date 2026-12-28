package com.browntowndev.enclave.application.usecase.settings

import app.cash.turbine.test
import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.SetByokModelEnabledOutcome
import com.browntowndev.enclave.domain.model.config.SetLocalModelEnabledOutcome
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ByokLocalEnabledModelsUseCasesTest {
    private fun openRouterApiPort(): FakeApiModelPort =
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
                        displayName = "One",
                    ),
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-or-2"),
                        apiCredentialsId = ApiCredentialsId("cred-or"),
                        modelId = "anthropic/claude-sonnet-4.5",
                        displayName = "Two",
                    ),
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-oai-1"),
                        apiCredentialsId = ApiCredentialsId("cred-oai"),
                        modelId = "gpt-4o",
                        displayName = "Other provider",
                    ),
                ),
            )
        }

    @Test
    fun `byok observe streams updates after toggle`() =
        runTest {
            val port = FakeByokEnabledModelsPort()
            val observe = ObserveByokEnabledModelsUseCase(port)
            val setEnabled =
                SetByokModelEnabledUseCase(ByokEnabledModelsGuard(port), FakeDefaultModelPort(), openRouterApiPort())

            observe().test {
                assertEquals(ByokEnabledModelsState(), awaitItem())
                assertEquals(SetByokModelEnabledOutcome.Updated, setEnabled("cfg-or-1", enabled = false))
                assertEquals(
                    ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-2"), isSeeded = true),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `byok disable while unseeded seeds with visible OpenRouter ids minus config`() =
        runTest {
            val port = FakeByokEnabledModelsPort()
            val setEnabled =
                SetByokModelEnabledUseCase(ByokEnabledModelsGuard(port), FakeDefaultModelPort(), openRouterApiPort())

            assertEquals(SetByokModelEnabledOutcome.Updated, setEnabled("cfg-or-1", enabled = false))
            assertEquals(setOf("cfg-or-2"), port.getState().enabledConfigIds)
            assertTrue(port.getState().isSeeded)
        }

    @Test
    fun `byok enable while unseeded seeds with all visible OpenRouter ids`() =
        runTest {
            val port = FakeByokEnabledModelsPort()
            val setEnabled =
                SetByokModelEnabledUseCase(ByokEnabledModelsGuard(port), FakeDefaultModelPort(), openRouterApiPort())

            assertEquals(SetByokModelEnabledOutcome.Updated, setEnabled("cfg-or-2", enabled = true))
            assertEquals(setOf("cfg-or-1", "cfg-or-2"), port.getState().enabledConfigIds)
        }

    @Test
    fun `byok unseeded baseline excludes assigned non-OpenRouter configs`() =
        runTest {
            val port = FakeByokEnabledModelsPort()
            val defaultPort =
                FakeDefaultModelPort().apply {
                    seed(
                        listOf(
                            DefaultModelAssignment.fromTarget(
                                ModelType.MAIN,
                                DefaultModelTarget.Api(ApiModelConfigurationId("cfg-oai-1")),
                            ),
                        ),
                    )
                }
            val setEnabled =
                SetByokModelEnabledUseCase(ByokEnabledModelsGuard(port), defaultPort, openRouterApiPort())

            assertEquals(SetByokModelEnabledOutcome.Updated, setEnabled("cfg-or-1", enabled = false))
            assertEquals(setOf("cfg-or-2"), port.getState().enabledConfigIds)
        }

    @Test
    fun `byok blank config id is rejected without seeding`() =
        runTest {
            val port = FakeByokEnabledModelsPort()
            val setEnabled =
                SetByokModelEnabledUseCase(ByokEnabledModelsGuard(port), FakeDefaultModelPort(), openRouterApiPort())

            assertEquals(SetByokModelEnabledOutcome.InvalidModelId, setEnabled("   ", enabled = true))
            assertFalse(port.getState().isSeeded)
        }

    @Test
    fun `byok disabling actively assigned config is blocked`() =
        runTest {
            val port =
                FakeByokEnabledModelsPort(
                    ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-1", "cfg-or-2"), isSeeded = true),
                )
            val defaultPort =
                FakeDefaultModelPort().apply {
                    seed(
                        listOf(
                            DefaultModelAssignment.fromTarget(
                                ModelType.MAIN,
                                DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")),
                            ),
                        ),
                    )
                }
            val setEnabled = SetByokModelEnabledUseCase(ByokEnabledModelsGuard(port), defaultPort, openRouterApiPort())

            assertEquals(
                SetByokModelEnabledOutcome.BlockedByActiveAssignments(setOf(ModelType.MAIN)),
                setEnabled("cfg-or-1", enabled = false),
            )
            assertTrue("cfg-or-1" in port.getState().enabledConfigIds)
        }

    private fun localAsset(
        displayName: String,
        vararg configIds: String,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId(displayName),
                    displayName = displayName,
                    huggingFaceModelName = displayName,
                    remoteFileName = "$displayName.bin",
                    localFileName = "$displayName.bin",
                    sha256 = "sha-$displayName",
                    sizeInBytes = 1L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations =
                configIds.map { configId ->
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId(configId),
                        localModelId = LocalModelId(displayName),
                        displayName = configId,
                        maxTokens = 2048,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.9,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "",
                    )
                },
        )

    @Test
    fun `local disable while unseeded seeds with visible local ids minus config`() =
        runTest {
            val port = FakeLocalEnabledModelsPort()
            val localPort = FakeLocalModelPort()
            localPort.upsertLocalAsset(localAsset("Qwen", "loc-1", "loc-2"))
            val setEnabled =
                SetLocalModelEnabledUseCase(LocalEnabledModelsGuard(port), FakeDefaultModelPort(), localPort)

            assertEquals(SetLocalModelEnabledOutcome.Updated, setEnabled("loc-1", enabled = false))
            assertEquals(
                LocalEnabledModelsState(enabledConfigIds = setOf("loc-2"), isSeeded = true),
                port.getState(),
            )
        }

    @Test
    fun `local enable while unseeded seeds with all visible local ids`() =
        runTest {
            val port = FakeLocalEnabledModelsPort()
            val localPort = FakeLocalModelPort()
            localPort.upsertLocalAsset(localAsset("Qwen", "loc-1", "loc-2"))
            val setEnabled =
                SetLocalModelEnabledUseCase(LocalEnabledModelsGuard(port), FakeDefaultModelPort(), localPort)

            assertEquals(SetLocalModelEnabledOutcome.Updated, setEnabled("loc-2", enabled = true))
            assertEquals(
                LocalEnabledModelsState(enabledConfigIds = setOf("loc-1", "loc-2"), isSeeded = true),
                port.getState(),
            )
        }

    @Test
    fun `local blank config id is rejected without seeding`() =
        runTest {
            val port = FakeLocalEnabledModelsPort()
            val setEnabled =
                SetLocalModelEnabledUseCase(LocalEnabledModelsGuard(port), FakeDefaultModelPort(), FakeLocalModelPort())

            assertEquals(SetLocalModelEnabledOutcome.InvalidModelId, setEnabled(" ", enabled = false))
            assertFalse(port.getState().isSeeded)
        }

    @Test
    fun `local disabling actively assigned config is blocked`() =
        runTest {
            val port =
                FakeLocalEnabledModelsPort(
                    LocalEnabledModelsState(enabledConfigIds = setOf("loc-1"), isSeeded = true),
                )
            val defaultPort =
                FakeDefaultModelPort().apply {
                    seed(
                        listOf(
                            DefaultModelAssignment.fromTarget(
                                ModelType.DEFAULT,
                                DefaultModelTarget.Local(LocalModelConfigurationId("loc-1")),
                            ),
                        ),
                    )
                }
            val setEnabled =
                SetLocalModelEnabledUseCase(LocalEnabledModelsGuard(port), defaultPort, FakeLocalModelPort())

            assertEquals(
                SetLocalModelEnabledOutcome.BlockedByActiveAssignments(setOf(ModelType.DEFAULT)),
                setEnabled("loc-1", enabled = false),
            )
            assertTrue(port.getState().isEnabled("loc-1"))
        }

    @Test
    fun `local observe streams unseeded state initially`() =
        runTest {
            val observe = ObserveLocalEnabledModelsUseCase(FakeLocalEnabledModelsPort())

            observe().test {
                assertEquals(LocalEnabledModelsState(), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }
}

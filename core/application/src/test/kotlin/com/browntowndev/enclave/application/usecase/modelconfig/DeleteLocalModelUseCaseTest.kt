package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelFileScanner
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** ENC-1045 R1: a disabled replacement default is skipped; the delete fails closed. */
class DeleteLocalModelUseCaseTest {
    private val targetId = LocalModelId("model-a")
    private val targetConfigId = LocalModelConfigurationId("cfg-a")
    private val otherId = LocalModelId("model-b")
    private val otherConfigId = LocalModelConfigurationId("cfg-b")

    private fun asset(
        id: LocalModelId,
        configId: LocalModelConfigurationId,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = id,
                    displayName = id.value,
                    huggingFaceModelName = id.value,
                    remoteFileName = "${id.value}.bin",
                    localFileName = "${id.value}.bin",
                    sha256 = "sha-${id.value}",
                    sizeInBytes = 1L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = configId,
                        localModelId = id,
                        displayName = configId.value,
                        maxTokens = 2048,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.9,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "",
                    ),
                ),
        )

    private inner class Fixture(
        localEnabledState: LocalEnabledModelsState = LocalEnabledModelsState(),
        byokEnabledState: ByokEnabledModelsState = ByokEnabledModelsState(),
    ) {
        val localModelPort = FakeLocalModelPort()
        val defaultModelPort = FakeDefaultModelPort()
        val apiModelPort = FakeApiModelPort()
        val scanner = FakeModelFileScanner()
        val useCase =
            DeleteLocalModelUseCase(
                localModelPort,
                defaultModelPort,
                scanner,
                apiModelPort,
                FakeLocalEnabledModelsPort(localEnabledState),
                FakeByokEnabledModelsPort(byokEnabledState),
            )

        init {
            val target = asset(targetId, targetConfigId)
            val other = asset(otherId, otherConfigId)
            localModelPort.setAssets(listOf(target, other))
            localModelPort.seedAssetForConfig(targetConfigId, target)
            localModelPort.seedAssetForConfig(otherConfigId, other)
            defaultModelPort.seed(
                listOf(
                    DefaultModelAssignment(modelType = ModelType.MAIN, localConfigId = targetConfigId),
                ),
            )
        }
    }

    @Test
    fun `disabled local replacement is rejected and nothing is deleted or reassigned`() =
        runTest {
            val fixture =
                Fixture(
                    localEnabledState = LocalEnabledModelsState(enabledConfigIds = emptySet(), isSeeded = true),
                )

            val result = fixture.useCase(targetId, replacementLocalConfigId = otherConfigId)

            assertTrue(result.isFailure)
            assertEquals(
                targetConfigId,
                fixture.defaultModelPort.getDefault(ModelType.MAIN)?.localConfigId,
            )
            assertTrue(
                fixture.localModelPort.getAllConfigurationsForAsset(targetId).isNotEmpty(),
            )
            assertTrue(fixture.scanner.deletedModelIds.isEmpty())
        }

    @Test
    fun `enabled local replacement is assigned and the model is deleted`() =
        runTest {
            val fixture =
                Fixture(
                    localEnabledState =
                        LocalEnabledModelsState(enabledConfigIds = setOf("cfg-b"), isSeeded = true),
                )

            val result = fixture.useCase(targetId, replacementLocalConfigId = otherConfigId)

            assertTrue(result.isSuccess)
            assertEquals(
                otherConfigId,
                fixture.defaultModelPort.getDefault(ModelType.MAIN)?.localConfigId,
            )
            assertTrue(fixture.localModelPort.getAllConfigurationsForAsset(targetId).isEmpty())
        }

    @Test
    fun `disabled OpenRouter API replacement is rejected and nothing changes`() =
        runTest {
            val fixture =
                Fixture(
                    byokEnabledState = ByokEnabledModelsState(enabledConfigIds = emptySet(), isSeeded = true),
                )
            fixture.apiModelPort.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("cred-or"),
                        displayName = "OpenRouter",
                        provider = ApiProvider.OPENROUTER,
                        credentialAlias = "openrouter",
                    ),
                ),
            )
            fixture.apiModelPort.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-or-1"),
                        apiCredentialsId = ApiCredentialsId("cred-or"),
                        modelId = "openai/gpt-5",
                        displayName = "OR",
                    ),
                ),
            )

            val result = fixture.useCase(targetId, replacementApiConfigId = ApiModelConfigurationId("cfg-or-1"))

            assertTrue(result.isFailure)
            assertEquals(
                targetConfigId,
                fixture.defaultModelPort.getDefault(ModelType.MAIN)?.localConfigId,
            )
            assertTrue(
                fixture.localModelPort.getAllConfigurationsForAsset(targetId).isNotEmpty(),
            )
        }
}

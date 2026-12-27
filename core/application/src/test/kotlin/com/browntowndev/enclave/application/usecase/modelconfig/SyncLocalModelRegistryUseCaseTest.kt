package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** ENC-1045 R1: sync must not assign a local config disabled in the local set. */
class SyncLocalModelRegistryUseCaseTest {
    private val configId = LocalModelConfigurationId("loc-1")

    private fun asset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("model-1"),
                    displayName = "Qwen",
                    huggingFaceModelName = "qwen",
                    remoteFileName = "qwen.bin",
                    localFileName = "qwen.bin",
                    sha256 = "sha-qwen",
                    sizeInBytes = 1L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = configId,
                        localModelId = LocalModelId("model-1"),
                        displayName = "Default",
                        maxTokens = 2048,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.9,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "",
                        defaultAssignments = listOf(ModelType.DEFAULT),
                    ),
                ),
        )

    /** Adds asset-by-id lookup over the delegate's stored assets. */
    private class SyncLocalModelPort(
        delegate: FakeLocalModelPort,
    ) : LocalModelPort by delegate {
        private val backing = delegate

        override suspend fun getAssetById(id: LocalModelId): LocalModelAsset? =
            backing.getAllLocalAssets().firstOrNull { it.metadata.id == id } ?: backing.getAssetById(id)
    }

    private fun build(
        localEnabledState: LocalEnabledModelsState,
        defaultModelPort: FakeDefaultModelPort = FakeDefaultModelPort(),
    ): Pair<SyncLocalModelRegistryUseCase, FakeDefaultModelPort> =
        SyncLocalModelRegistryUseCase(
            SyncLocalModelPort(FakeLocalModelPort()),
            defaultModelPort,
            FakeTransactionProvider(),
            FakeLocalEnabledModelsPort(localEnabledState),
        ) to defaultModelPort

    @Test
    fun `unseeded local set assigns the synced config as default`() =
        runTest {
            val (useCase, defaultModelPort) = build(LocalEnabledModelsState())

            val resolved = useCase(ModelType.DEFAULT, asset(), assignAsDefault = true)

            assertEquals(configId, resolved.selectedConfig.id)
            assertEquals(configId, defaultModelPort.getDefault(ModelType.DEFAULT)?.localConfigId)
        }

    @Test
    fun `seeded local set without the synced config syncs but assigns no default`() =
        runTest {
            val (useCase, defaultModelPort) =
                build(
                    LocalEnabledModelsState(enabledConfigIds = setOf("loc-other"), isSeeded = true),
                )

            val resolved = useCase(ModelType.DEFAULT, asset(), assignAsDefault = true)

            assertEquals(configId, resolved.selectedConfig.id)
            assertNull(defaultModelPort.getDefault(ModelType.DEFAULT)?.localConfigId)
        }
}

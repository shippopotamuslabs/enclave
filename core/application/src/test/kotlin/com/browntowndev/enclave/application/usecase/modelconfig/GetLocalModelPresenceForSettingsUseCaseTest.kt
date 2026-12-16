package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GetLocalModelPresenceForSettingsUseCaseTest {
    private val verifier = FakeModelPackVerifierPort()
    private val localModelPort = FakeLocalModelPort()
    private val useCase = GetLocalModelPresenceForSettingsUseCase(verifier, localModelPort)

    private fun standaloneAsset(
        id: String,
        sha256: String,
        withConfig: Boolean = true,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId(id),
                    displayName = "Standalone $id",
                    huggingFaceModelName = "test/$id",
                    remoteFileName = "$id.gguf",
                    localFileName = "$id.gguf",
                    sha256 = sha256,
                    sizeInBytes = 1_000_000L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations =
                if (withConfig) {
                    listOf(
                        LocalModelConfiguration(
                            id = LocalModelConfigurationId("config-$id"),
                            localModelId = LocalModelId(id),
                            displayName = "Default",
                            maxTokens = 4096,
                            contextWindow = 4096,
                            temperature = 0.7,
                            topP = 0.95,
                            topK = 40,
                            repetitionPenalty = 1.1,
                            systemPrompt = "",
                        ),
                    )
                } else {
                    emptyList()
                },
        )

    @Test
    fun `standalone model absent on disk needs download`() =
        runTest {
            val asset = standaloneAsset("qwen", sha256 = "aaaa")
            localModelPort.setAssets(listOf(asset))
            verifier.standalonePresenceByAssetId[asset.metadata.id] = PackPresenceState.NEEDS_DOWNLOAD

            val rows = useCase()

            val row = rows.getValue(asset.metadata.id)
            assertEquals(PackPresenceState.NEEDS_DOWNLOAD, row.presence)
            assertFalse(row.hasFailedDownload)
        }

    @Test
    fun `standalone model present on disk is installed`() =
        runTest {
            val asset = standaloneAsset("gemma", sha256 = "bbbb")
            localModelPort.setAssets(listOf(asset))
            verifier.standalonePresenceByAssetId[asset.metadata.id] = PackPresenceState.INSTALLED

            val rows = useCase()

            assertEquals(PackPresenceState.INSTALLED, rows.getValue(asset.metadata.id).presence)
        }

    @Test
    fun `failed download sha flags the row regardless of case`() =
        runTest {
            val asset = standaloneAsset("jamba", sha256 = "CCCC")
            localModelPort.setAssets(listOf(asset))
            verifier.standalonePresenceByAssetId[asset.metadata.id] = PackPresenceState.NEEDS_DOWNLOAD

            val rows = useCase(failedDownloadShas = setOf("cccc"))

            assertTrue(rows.getValue(asset.metadata.id).hasFailedDownload)
        }

    @Test
    fun `retained zip presence is not needs download`() =
        runTest {
            val asset = standaloneAsset("zipready", sha256 = "dddd", withConfig = false)
            localModelPort.setAssets(listOf(asset))
            verifier.standalonePresenceByAssetId[asset.metadata.id] = PackPresenceState.ZIP_READY_TO_INSTALL

            val rows = useCase()

            assertEquals(PackPresenceState.ZIP_READY_TO_INSTALL, rows.getValue(asset.metadata.id).presence)
        }
}

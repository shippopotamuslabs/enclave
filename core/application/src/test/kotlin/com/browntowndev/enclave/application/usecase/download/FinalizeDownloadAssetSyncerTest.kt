package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.FakeUtilityModelPort
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelTestFixture
import com.browntowndev.enclave.application.usecase.modelconfig.SyncLocalModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncUtilityModelRegistryUseCase
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * ENC-654: a catalog config whose legacy `thinking` assignment the mapper
 * collapsed to [ModelType.DEFAULT] must seed the DEFAULT slot on download
 * finalize, instead of dead-ending in the deprecated-slot rejection.
 */
class FinalizeDownloadAssetSyncerTest {
    private val configId = LocalModelConfigurationId("cfg-thinking-1")

    /** Adds asset-by-id lookup over the delegate's stored assets. */
    private class SyncLocalModelPort(
        delegate: FakeLocalModelPort,
    ) : LocalModelPort by delegate {
        private val backing = delegate

        override suspend fun getAssetById(id: LocalModelId): LocalModelAsset? =
            backing.getAllLocalAssets().firstOrNull { it.metadata.id == id } ?: backing.getAssetById(id)
    }

    private fun assetWithDefaultAssignment(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("gemma-1"),
                    displayName = "Gemma 4 E4B",
                    huggingFaceModelName = "gemma-4-e4b",
                    remoteFileName = "gemma-4-E4B-it.litertlm",
                    localFileName = "gemma-4-E4B-it.litertlm",
                    sha256 = "sha-gemma",
                    sizeInBytes = 1L,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = configId,
                        localModelId = LocalModelId("gemma-1"),
                        displayName = "Thinking",
                        maxTokens = 2048,
                        contextWindow = 8192,
                        temperature = 0.05,
                        topP = 0.9,
                        topK = 50,
                        repetitionPenalty = 1.05,
                        systemPrompt = "",
                        thinkingEnabled = true,
                        // Post-mapper shape of a legacy ["thinking"] catalog assignment.
                        defaultAssignments = listOf(ModelType.DEFAULT),
                    ),
                ),
        )

    @Test
    fun `syncSlotAsset assigns the DEFAULT slot for a mapped legacy thinking assignment`() =
        runTest {
            val defaultModelPort = FakeDefaultModelPort()
            val localModelPort = FakeLocalModelPort()
            val setDefault =
                SetDefaultModelTestFixture(
                    enabledModelsGuard = EnabledModelsGuard(FakeEnabledModelsPort()),
                ).apply {
                    defaultModelRepository = defaultModelPort
                    localModelRepository = localModelPort
                }.build()
            val syncer =
                FinalizeDownloadAssetSyncer(
                    syncLocalModelRegistryUseCase =
                        SyncLocalModelRegistryUseCase(
                            SyncLocalModelPort(localModelPort),
                            defaultModelPort,
                            FakeTransactionProvider(),
                            FakeLocalEnabledModelsPort(),
                        ),
                    syncUtilityModelRegistryUseCase =
                        SyncUtilityModelRegistryUseCase(FakeUtilityModelPort()),
                    setDefaultModelUseCase = setDefault,
                    defaultModelRepository = defaultModelPort,
                    localModelRepository = localModelPort,
                    qnnPackInstaller =
                        object : QnnPackInstallerPort {
                            override suspend fun installIfNeeded(
                                metadata: LocalModelMetadata,
                                progressListener: com.browntowndev.enclave.application.port.download.QnnPackInstallProgressListener?,
                            ): Boolean = true
                        },
                    fileDownloader =
                        object : FileDownloaderPort {
                            override suspend fun downloadFile(
                                config: FileDownloaderPort.FileDownloadConfig,
                                downloadUrl: String,
                                targetDir: ModelDownloadDir,
                                existingBytes: Long,
                                progressCallback: FileDownloaderPort.ProgressCallback?,
                            ): FileDownloaderPort.DownloadResult =
                                FileDownloaderPort.DownloadResult(
                                    filePath = DownloadedModelPath("unused"),
                                    bytesDownloaded = 0,
                                    totalBytes = 0,
                                    isResumed = false,
                                )

                            override fun isDownloadCompleteOnDisk(
                                targetDir: ModelDownloadDir,
                                filename: ModelFileName,
                                expectedSizeBytes: Long,
                            ): Boolean = false

                            override fun downloadedFileExists(
                                targetDir: ModelDownloadDir,
                                filename: ModelFileName,
                            ): Boolean = false

                            override fun prepareResumeOffset(
                                targetDir: ModelDownloadDir,
                                filename: ModelFileName,
                            ): Long = 0

                            override suspend fun getServerFileSize(url: String): Long? = null
                        },
                )

            syncer.syncSlotAsset(assetWithDefaultAssignment())

            val assignment = defaultModelPort.getDefault(ModelType.DEFAULT)
            assertEquals(configId, assignment?.localConfigId)
            @Suppress("DEPRECATION")
            assertNull(defaultModelPort.getDefault(ModelType.THINKING))
        }
}

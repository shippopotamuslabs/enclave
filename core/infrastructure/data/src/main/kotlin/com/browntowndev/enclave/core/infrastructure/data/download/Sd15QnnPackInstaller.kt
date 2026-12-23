package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.JuggernautXlQnnPackCatalog
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import com.browntowndev.enclave.domain.model.download.SdxlQnnPackCatalog
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationPaths
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallProgressListener
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Sd15QnnPackInstaller
    @Inject
    constructor(
        private val externalFilesDirectory: ExternalFilesDirectoryPort,
        private val logger: LoggingPort,
        private val manifestStore: QnnPackManifestStore,
    ) : QnnPackInstallerPort {
        private val delegate =
            Sd15QnnPackInstallerDelegate(
                externalFilesDirectory = externalFilesDirectory,
                logger = logger,
                manifestStore = manifestStore,
            )

        override suspend fun installIfNeeded(
            metadata: LocalModelMetadata,
            progressListener: QnnPackInstallProgressListener?,
        ): Boolean =
            withContext(Dispatchers.IO) {
                when (metadata.utilityType) {
                    UtilityType.SD15_QNN_PACK -> {
                        // The SD15 weights slot is variant-substituted per device: NPU-capable
                        // tiers get a QNN zip, older tiers get the MNN CPU zip, which extracts
                        // to the sd15-cpu directory the MNN backend launches from.
                        val isCpuVariant =
                            Sd15QnnPackCatalog
                                .variantForAsset(metadata.sha256, metadata.localFileName)
                                ?.isCpuMnn == true
                        if (isCpuVariant) {
                            delegate.installQnnPack(
                                metadata = metadata,
                                packSubdir = LocalImageGenerationPaths.SD15_CPU_SUBDIR,
                                variantLookup = Sd15QnnPackCatalog::findBySha256,
                                label = "SD15 CPU",
                                progressListener = progressListener,
                                artifactsPresent = LocalImageGenerationPaths::hasMnnArtifacts,
                            )
                        } else {
                            delegate.installQnnPack(
                                metadata = metadata,
                                packSubdir = LocalImageGenerationPaths.SD15_QNN_SUBDIR,
                                variantLookup = Sd15QnnPackCatalog::findBySha256,
                                label = "SD15",
                                progressListener = progressListener,
                                artifactsPresent = LocalImageGenerationPaths::hasSd15QnnArtifacts,
                            )
                        }
                    }
                    UtilityType.SDXL_QNN_PACK ->
                        delegate.installQnnPack(
                            metadata = metadata,
                            packSubdir = LocalImageGenerationPaths.SDXL_QNN_SUBDIR,
                            variantLookup = SdxlQnnPackCatalog::findBySha256,
                            label = "SDXL",
                            progressListener = progressListener,
                            artifactsPresent = LocalImageGenerationPaths::hasSdxlQnnArtifacts,
                        )
                    UtilityType.JUGGERNAUT_XL_QNN_PACK ->
                        delegate.installQnnPack(
                            metadata = metadata,
                            packSubdir = LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR,
                            variantLookup = JuggernautXlQnnPackCatalog::findBySha256,
                            label = "Juggernaut XL",
                            progressListener = progressListener,
                            artifactsPresent = LocalImageGenerationPaths::hasJuggernautImageEditArtifacts,
                        )
                    else -> false
                }
            }
    }

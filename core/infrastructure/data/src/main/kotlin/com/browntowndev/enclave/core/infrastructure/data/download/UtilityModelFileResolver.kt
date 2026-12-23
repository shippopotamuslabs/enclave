package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.application.port.repository.UtilityModelPort
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.config.UtilityModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.JuggernautXlQnnPackCatalog
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import com.browntowndev.enclave.domain.model.download.SdxlQnnPackCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UtilityModelFileResolver
    @Inject
    constructor(
        private val externalFilesDirectory: ExternalFilesDirectoryPort,
        private val utilityModelRepository: UtilityModelPort,
        private val manifestStore: QnnPackManifestStore,
    ) : UtilityModelFilePort {
        override suspend fun resolveUtilityModelPath(utilityType: UtilityType): DownloadedModelPath? =
            withContext(Dispatchers.IO) {
                val metadata = utilityModelRepository.getByUtilityType(utilityType) ?: return@withContext null
                val modelsDir = File(externalFilesDirectory.externalFilesDir()?.raw, ModelConfig.MODELS_DIR)
                when (utilityType) {
                    UtilityType.SD15_QNN_PACK -> resolveSd15Pack(metadata, modelsDir)
                    UtilityType.SDXL_QNN_PACK -> resolveSdxlPack(metadata.sha256, modelsDir)
                    UtilityType.JUGGERNAUT_XL_QNN_PACK -> resolveJuggernautPack(metadata.sha256, modelsDir)
                    else ->
                        resolvePlainFile(
                            modelsDir = modelsDir,
                            fileName = metadata.localFileName,
                            expectedSizeInBytes = metadata.sizeInBytes,
                            expectedSha256 = metadata.sha256,
                        )
                }
            }

        private fun resolveSd15Pack(
            metadata: UtilityModelMetadata,
            modelsDir: File,
        ): DownloadedModelPath? {
            val packSubdir =
                if (Sd15QnnPackCatalog.variantForAsset(metadata.sha256, metadata.localFileName)?.isCpuMnn == true) {
                    LocalImageGenerationPaths.SD15_CPU_SUBDIR
                } else {
                    LocalImageGenerationPaths.SD15_QNN_SUBDIR
                }
            val artifactsCheck =
                if (packSubdir == LocalImageGenerationPaths.SD15_CPU_SUBDIR) {
                    LocalImageGenerationPaths::hasMnnArtifacts
                } else {
                    LocalImageGenerationPaths::hasSd15QnnArtifacts
                }
            val packDir = File(modelsDir, packSubdir)
            return verifiedPackPath(packSubdir, metadata.sha256, packDir, artifactsCheck)
        }

        private fun resolveSdxlPack(
            expectedPackSha256: String,
            modelsDir: File,
        ): DownloadedModelPath? {
            val packDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR)
            return verifiedPackPath(
                LocalImageGenerationPaths.SDXL_QNN_SUBDIR,
                expectedPackSha256,
                packDir,
                LocalImageGenerationPaths::hasSdxlQnnArtifacts,
            )
        }

        private fun resolveJuggernautPack(
            expectedPackSha256: String,
            modelsDir: File,
        ): DownloadedModelPath? {
            val packDir = File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR)
            return verifiedPackPath(
                LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR,
                expectedPackSha256,
                packDir,
                LocalImageGenerationPaths::hasJuggernautXlQnnArtifacts,
            )
        }

        private fun resolvePlainFile(
            modelsDir: File,
            fileName: String,
            expectedSizeInBytes: Long,
            expectedSha256: String,
        ): DownloadedModelPath? {
            val file = safeFile(modelsDir, fileName)
            return if (file.matches(expectedSizeInBytes, expectedSha256)) {
                DownloadedModelPath(file.absolutePath)
            } else {
                null
            }
        }

        override suspend fun resolveLocalModelPath(metadata: LocalModelMetadata): DownloadedModelPath? =
            withContext(Dispatchers.IO) {
                if (metadata.localFileName.isBlank()) return@withContext null
                val modelsDir = File(externalFilesDirectory.externalFilesDir()?.raw, ModelConfig.MODELS_DIR)
                SdxlQnnPackCatalog.findBySha256(metadata.sha256)?.let {
                    val packDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR)
                    verifiedPackPath(
                        LocalImageGenerationPaths.SDXL_QNN_SUBDIR,
                        metadata.sha256,
                        packDir,
                        LocalImageGenerationPaths::hasSdxlQnnArtifacts,
                    )?.let { return@withContext it }
                }
                JuggernautXlQnnPackCatalog.findBySha256(metadata.sha256)?.let {
                    val packDir = File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR)
                    verifiedPackPath(
                        LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR,
                        metadata.sha256,
                        packDir,
                        LocalImageGenerationPaths::hasJuggernautXlQnnArtifacts,
                    )?.let { return@withContext it }
                }
                resolvePlainFile(
                    modelsDir = modelsDir,
                    fileName = metadata.localFileName,
                    expectedSizeInBytes = metadata.sizeInBytes,
                    expectedSha256 = metadata.sha256,
                )
            }

        private fun verifiedPackPath(
            packSubdir: String,
            expectedPackSha256: String,
            packDir: File,
            artifactsPresent: (File) -> Boolean,
        ): DownloadedModelPath? =
            if (artifactsPresent(packDir) && manifestStore.verifyPack(packSubdir, expectedPackSha256, packDir)) {
                DownloadedModelPath(packDir.absolutePath)
            } else {
                null
            }

        private fun isSafeChildOf(
            child: File,
            parent: File,
        ): Boolean {
            val childCanonical = child.canonicalPath
            val parentCanonical = parent.canonicalPath + File.separator
            return childCanonical.startsWith(parentCanonical)
        }

        private fun safeFile(
            parentDir: File,
            filename: String,
        ): File {
            require(filename.isNotBlank()) { "Utility model filename must not be blank." }

            val safeName = File(filename).name
            val resolvedFile = File(parentDir, safeName)
            require(isSafeChildOf(resolvedFile, parentDir)) {
                "Resolved utility model path escapes model directory."
            }
            return resolvedFile
        }

        private fun File.matches(
            expectedSizeInBytes: Long,
            expectedSha256: String,
        ): Boolean =
            try {
                exists() &&
                    length() == expectedSizeInBytes &&
                    sha256Hex().equals(expectedSha256, ignoreCase = true)
            } catch (_: Exception) {
                false
            }
    }

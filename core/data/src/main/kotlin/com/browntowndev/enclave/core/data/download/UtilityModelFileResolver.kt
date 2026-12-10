package com.browntowndev.enclave.core.data.download

import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.JuggernautXlQnnPackCatalog
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import com.browntowndev.enclave.domain.model.download.SdxlQnnPackCatalog
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationPaths
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.download.HashingPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.application.port.repository.UtilityModelRepositoryPort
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
        private val utilityModelRepository: UtilityModelRepositoryPort,
        private val hashingPort: HashingPort,
        private val manifestStore: QnnPackManifestStore,
    ) : UtilityModelFilePort {
        override suspend fun resolveUtilityModelPath(utilityType: UtilityType): String? =
            withContext(Dispatchers.IO) {
                val metadata = utilityModelRepository.getByUtilityType(utilityType) ?: return@withContext null
                val modelsDir = File(externalFilesDirectory.externalFilesDir(), ModelConfig.MODELS_DIR)
                if (utilityType == UtilityType.SD15_QNN_PACK) {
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
                    return@withContext verifiedPackPath(packSubdir, metadata.sha256, packDir, artifactsCheck)
                }
                if (utilityType == UtilityType.SDXL_QNN_PACK) {
                    val packDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR)
                    return@withContext verifiedPackPath(
                        LocalImageGenerationPaths.SDXL_QNN_SUBDIR,
                        metadata.sha256,
                        packDir,
                        LocalImageGenerationPaths::hasSdxlQnnArtifacts,
                    )
                }
                if (utilityType == UtilityType.JUGGERNAUT_XL_QNN_PACK) {
                    val packDir = File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR)
                    return@withContext verifiedPackPath(
                        LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR,
                        metadata.sha256,
                        packDir,
                        LocalImageGenerationPaths::hasJuggernautXlQnnArtifacts,
                    )
                }
                val file = safeFile(modelsDir, metadata.localFileName)
                if (file.matches(metadata.sizeInBytes, metadata.sha256)) {
                    file.absolutePath
                } else {
                    null
                }
            }

        override suspend fun resolveLocalModelPath(metadata: LocalModelMetadata): String? =
            withContext(Dispatchers.IO) {
                if (metadata.localFileName.isBlank()) return@withContext null
                val modelsDir = File(externalFilesDirectory.externalFilesDir(), ModelConfig.MODELS_DIR)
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
                val file = safeFile(modelsDir, metadata.localFileName)
                if (file.matches(metadata.sizeInBytes, metadata.sha256)) {
                    file.absolutePath
                } else {
                    null
                }
            }

        private fun verifiedPackPath(
            packSubdir: String,
            expectedPackSha256: String,
            packDir: File,
            artifactsPresent: (File) -> Boolean,
        ): String? =
            if (artifactsPresent(packDir) && manifestStore.verifyPack(packSubdir, expectedPackSha256, packDir)) {
                packDir.absolutePath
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
                    hashingPort.calculateSha256(absolutePath).equals(expectedSha256, ignoreCase = true)
            } catch (_: Exception) {
                false
            }
    }

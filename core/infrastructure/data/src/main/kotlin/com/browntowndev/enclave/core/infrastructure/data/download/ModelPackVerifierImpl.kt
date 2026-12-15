package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.device.SnapdragonTier
import com.browntowndev.enclave.domain.model.download.JuggernautXlQnnPackCatalog
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackMemberStatus
import com.browntowndev.enclave.domain.model.download.ModelPackVerificationDepth
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import com.browntowndev.enclave.domain.model.download.SdxlQnnPackCatalog
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelFamily
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationPaths
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.download.HashingPort
import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ModelPackVerifierImpl
    @Inject
    constructor(
        private val externalFilesDirectory: ExternalFilesDirectoryPort,
        private val hashingPort: HashingPort,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
    ) : ModelPackVerifierPort {
        override suspend fun verifyPack(
            pack: ModelPack,
            depth: ModelPackVerificationDepth,
        ): ModelPackCompleteness =
            withContext(Dispatchers.IO) {
                val modelsDir = File(externalFilesDirectory.externalFilesDir(), ModelConfig.MODELS_DIR)
                val capabilities = capabilityPort.getCapabilities()
                // The SD15 weights member is variant-substituted per device: CPU-routed tiers
                // download the MNN zip, which installs under sd15-cpu instead of sd15-qnn.
                val isSd15CpuFallback =
                    pack.packId == LocalImagePackIds.SD15 &&
                        capabilities.sd15NpuSupported == LocalImageGenTriState.NO &&
                        capabilities.sd15CpuSupported == LocalImageGenTriState.YES
                val requiresImg2ImgEncoder =
                    pack.slot == ModelType.IMAGE_EDIT && pack.packId == LocalImagePackIds.JUGGERNAUT
                val img2ImgReady = isImg2ImgReady(modelsDir, requiresImg2ImgEncoder)
                val qnnUtilityBySha =
                    pack.members
                        .mapNotNull { member ->
                            member.asset.metadata.utilityType
                                ?.takeIf { it.isQnnZipPack }
                                ?.let { member.asset.metadata.sha256.lowercase() to it }
                        }.toMap()
                val qnnUtilityByFileName =
                    pack.members
                        .mapNotNull { member ->
                            member.asset.metadata.utilityType
                                ?.takeIf { it.isQnnZipPack }
                                ?.let { member.asset.metadata.localFileName.lowercase() to it }
                        }.toMap()

                val memberStatuses =
                    pack.members.map { member ->
                        verifyPackMember(
                            modelsDir = modelsDir,
                            member = member,
                            depth = depth,
                            isSd15CpuFallback = isSd15CpuFallback,
                            requiresImg2ImgEncoder = requiresImg2ImgEncoder,
                            img2ImgReady = img2ImgReady,
                            qnnUtilityBySha = qnnUtilityBySha,
                            qnnUtilityByFileName = qnnUtilityByFileName,
                        )
                    }
                val installedCount = memberStatuses.count { it.isVerifiedOnDisk }
                val totalCount = memberStatuses.size
                val baseComplete = installedCount == totalCount && totalCount > 0
                ModelPackCompleteness(
                    packId = pack.packId,
                    installedCount = installedCount,
                    totalCount = totalCount,
                    isComplete = baseComplete && img2ImgReady,
                    members = memberStatuses,
                )
            }

        override suspend fun verifyPackById(
            catalog: ParsedModelCatalog,
            packId: String,
            depth: ModelPackVerificationDepth,
        ): ModelPackCompleteness? {
            val pack = catalog.packById(packId) ?: return null
            return verifyPack(pack, depth)
        }

        private fun isImg2ImgReady(
            modelsDir: File,
            requiresImg2ImgEncoder: Boolean,
        ): Boolean {
            if (!requiresImg2ImgEncoder) {
                return true
            }
            val juggernautDir = File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR)
            // Resolve the artifact dir the same way the generator does: the QNN pack may
            // extract into a nested subdir, so vae_encoder.bin sits beside the other
            // artifacts there, not at the pack root.
            val launchDir =
                LocalImageGenerationPaths.resolveQnnLaunchDir(
                    resolvedStoragePath = juggernautDir.absolutePath,
                    family = LocalImageGenerationModelFamily.SDXL,
                    relativePackSubdir = LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR,
                )
            return LocalImageGenerationPaths.hasImg2ImgCapability(File(launchDir))
        }

        private fun verifyPackMember(
            modelsDir: File,
            member: com.browntowndev.enclave.domain.model.download.ModelPackMember,
            depth: ModelPackVerificationDepth,
            isSd15CpuFallback: Boolean,
            requiresImg2ImgEncoder: Boolean,
            img2ImgReady: Boolean,
            qnnUtilityBySha: Map<String, UtilityType>,
            qnnUtilityByFileName: Map<String, UtilityType>,
        ): ModelPackMemberStatus {
            val qnnType = resolveQnnPackType(member, qnnUtilityBySha, qnnUtilityByFileName)
            if (qnnType == null) {
                val verified = verifyPlainArtifacts(modelsDir, member, depth)
                return ModelPackMemberStatus(
                    role = member.role,
                    fileName = member.asset.metadata.localFileName,
                    isVerifiedOnDisk = verified,
                    isSourceZipPresentOnDisk = false,
                    sourceZipSha256 = null,
                )
            }

            val artifactsVerified =
                areQnnArtifactsVerified(
                    modelsDir = modelsDir,
                    qnnType = qnnType,
                    isSd15CpuFallback = isSd15CpuFallback,
                    requiresImg2ImgEncoder = requiresImg2ImgEncoder,
                    img2ImgReady = img2ImgReady,
                )
            val readyZipSha =
                if (!artifactsVerified) {
                    findReadySourceZipSha(
                        modelsDir = modelsDir,
                        member = member,
                        qnnType = qnnType,
                        isSd15CpuFallback = isSd15CpuFallback,
                        depth = depth,
                    )
                } else {
                    null
                }
            return ModelPackMemberStatus(
                role = member.role,
                fileName = member.asset.metadata.localFileName,
                isVerifiedOnDisk = artifactsVerified,
                isSourceZipPresentOnDisk = readyZipSha != null,
                sourceZipSha256 = readyZipSha,
            )
        }

        private fun resolveQnnPackType(
            member: com.browntowndev.enclave.domain.model.download.ModelPackMember,
            qnnUtilityBySha: Map<String, UtilityType>,
            qnnUtilityByFileName: Map<String, UtilityType>,
        ): UtilityType? {
            member.asset.metadata.utilityType?.let { type ->
                return if (type.isQnnZipPack) type else null
            }
            val shaKey = member.asset.metadata.sha256.lowercase()
            val fileKey = member.asset.metadata.localFileName.lowercase()
            return qnnUtilityBySha[shaKey]
                ?: qnnUtilityByFileName[fileKey]
                ?: when {
                    JuggernautXlQnnPackCatalog.variantForAsset(shaKey, fileKey) != null ->
                        UtilityType.JUGGERNAUT_XL_QNN_PACK
                    SdxlQnnPackCatalog.variantForAsset(shaKey, fileKey) != null -> UtilityType.SDXL_QNN_PACK
                    Sd15QnnPackCatalog.variantForAsset(shaKey, fileKey) != null -> UtilityType.SD15_QNN_PACK
                    else -> null
                }
        }

        private fun areQnnArtifactsVerified(
            modelsDir: File,
            qnnType: UtilityType,
            isSd15CpuFallback: Boolean,
            requiresImg2ImgEncoder: Boolean,
            img2ImgReady: Boolean,
        ): Boolean =
            when (qnnType) {
                UtilityType.SD15_QNN_PACK ->
                    if (isSd15CpuFallback) {
                        LocalImageGenerationPaths.hasMnnArtifacts(
                            File(modelsDir, LocalImageGenerationPaths.SD15_CPU_SUBDIR),
                        )
                    } else {
                        LocalImageGenerationPaths.hasSd15QnnArtifacts(
                            File(modelsDir, LocalImageGenerationPaths.SD15_QNN_SUBDIR),
                        )
                    }
                UtilityType.SDXL_QNN_PACK ->
                    LocalImageGenerationPaths.hasSdxlQnnArtifacts(
                        File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR),
                    )
                UtilityType.JUGGERNAUT_XL_QNN_PACK ->
                    LocalImageGenerationPaths.hasJuggernautXlQnnArtifacts(
                        File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR),
                    ) && (!requiresImg2ImgEncoder || img2ImgReady)
                else -> false
            }

        private data class ZipCandidate(
            val fileName: String,
            val sizeInBytes: Long,
            val sha256: String,
        )

        private fun findReadySourceZipSha(
            modelsDir: File,
            member: com.browntowndev.enclave.domain.model.download.ModelPackMember,
            qnnType: UtilityType,
            isSd15CpuFallback: Boolean,
            depth: ModelPackVerificationDepth,
        ): String? {
            val candidates =
                buildList {
                    if (qnnType == UtilityType.SD15_QNN_PACK && isSd15CpuFallback) {
                        val cpu = Sd15QnnPackCatalog.variantFor(SnapdragonTier.UNKNOWN)
                        add(ZipCandidate(cpu.localZipFileName, cpu.sizeInBytes, cpu.sha256))
                    }
                    add(
                        ZipCandidate(
                            fileName = member.asset.metadata.localFileName,
                            sizeInBytes = member.asset.metadata.sizeInBytes,
                            sha256 = member.asset.metadata.sha256,
                        ),
                    )
                }.distinctBy { it.fileName.lowercase() }

            return candidates
                .firstOrNull { candidate ->
                    val tempFile = safeFile(modelsDir, "${candidate.fileName}${ModelConfig.TEMP_EXTENSION}")
                    !tempFile.exists() &&
                        verifyArtifact(
                            modelsDir = modelsDir,
                            localFileName = candidate.fileName,
                            expectedSizeInBytes = candidate.sizeInBytes,
                            expectedSha256 = candidate.sha256,
                            depth = depth,
                        )
                }?.sha256
        }

        private fun verifyPlainArtifacts(
            modelsDir: File,
            member: com.browntowndev.enclave.domain.model.download.ModelPackMember,
            depth: ModelPackVerificationDepth,
        ): Boolean =
            member.asset.metadata.requiredArtifacts().all { artifact ->
                verifyArtifact(
                    modelsDir = modelsDir,
                    localFileName = artifact.localFileName,
                    expectedSizeInBytes = artifact.sizeInBytes,
                    expectedSha256 = artifact.sha256,
                    depth = depth,
                )
            }

        private fun verifyArtifact(
            modelsDir: File,
            localFileName: String,
            expectedSizeInBytes: Long,
            expectedSha256: String,
            depth: ModelPackVerificationDepth,
        ): Boolean {
            val file = safeFile(modelsDir, localFileName)
            return try {
                if (!file.exists() || file.length() != expectedSizeInBytes) {
                    return false
                }
                when (depth) {
                    ModelPackVerificationDepth.SIZE_ON_DISK -> true
                    ModelPackVerificationDepth.SHA256_INTEGRITY ->
                        hashingPort.calculateSha256(file.absolutePath).equals(expectedSha256, ignoreCase = true)
                }
            } catch (_: Exception) {
                false
            }
        }

        private fun safeFile(
            parentDir: File,
            filename: String,
        ): File {
            require(filename.isNotBlank()) { "Filename must not be blank" }
            val safeName = File(filename).name
            val resolvedFile = File(parentDir, safeName)
            val parentCanonical = parentDir.canonicalPath + File.separator
            require(resolvedFile.canonicalPath.startsWith(parentCanonical)) {
                "Resolved path escapes target directory: $filename"
            }
            return resolvedFile
        }
    }

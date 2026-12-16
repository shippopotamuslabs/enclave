package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackMemberStatus
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.ModelPackVerificationDepth
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.QnnPackResolution
import com.browntowndev.enclave.domain.model.download.QnnPackUtilityLookup
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.download.HashingPort
import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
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
    ) : ModelPackVerifierPort {
        override suspend fun verifyPack(
            pack: ModelPack,
            capabilities: LocalImageGenerationCapabilities,
            depth: ModelPackVerificationDepth,
        ): ModelPackCompleteness =
            withContext(Dispatchers.IO) {
                // The SD15 weights member is variant-substituted per device: CPU-routed tiers
                // download the MNN zip, which installs under sd15-cpu instead of sd15-qnn.
                val isSd15CpuFallback =
                    pack.packId == LocalImagePackIds.SD15 &&
                        capabilities.sd15NpuSupported == LocalImageGenTriState.NO &&
                        capabilities.sd15CpuSupported == LocalImageGenTriState.YES
                val context =
                    verificationContext(
                        depth = depth,
                        utilityLookup = QnnPackResolution.buildUtilityLookup(pack.members.map { it.asset }),
                        isSd15CpuFallback = isSd15CpuFallback,
                    )

                val memberStatuses =
                    pack.members.map { member ->
                        verifyAsset(context, member.asset, member.role)
                    }
                ModelPackCompleteness.fromMembers(
                    packId = pack.packId,
                    members = memberStatuses,
                )
            }

        override suspend fun verifyPackById(
            catalog: ParsedModelCatalog,
            packId: String,
            capabilities: LocalImageGenerationCapabilities,
            depth: ModelPackVerificationDepth,
        ): ModelPackCompleteness? {
            val pack = catalog.packById(packId) ?: return null
            return verifyPack(pack, capabilities, depth)
        }

        override suspend fun verifyStandalonePresence(
            asset: LocalModelAsset,
            capabilities: LocalImageGenerationCapabilities,
            depth: ModelPackVerificationDepth,
        ): PackPresenceState =
            withContext(Dispatchers.IO) {
                val utilityLookup = QnnPackResolution.buildUtilityLookup(listOf(asset))
                val qnnType = QnnPackResolution.resolveUtilityType(asset, utilityLookup)
                val isSd15CpuFallback =
                    qnnType == UtilityType.SD15_QNN_PACK &&
                        capabilities.sd15NpuSupported == LocalImageGenTriState.NO &&
                        capabilities.sd15CpuSupported == LocalImageGenTriState.YES
                val context =
                    verificationContext(
                        depth = depth,
                        utilityLookup = utilityLookup,
                        isSd15CpuFallback = isSd15CpuFallback,
                    )
                val status = verifyAsset(context, asset, ModelPackRole.DIFFUSION)
                ModelPackCompleteness.fromMembers(
                    packId = asset.metadata.id.value,
                    members = listOf(status),
                ).presenceState
            }

        private fun verificationContext(
            depth: ModelPackVerificationDepth,
            utilityLookup: QnnPackUtilityLookup,
            isSd15CpuFallback: Boolean,
        ): PackVerificationContext =
            PackVerificationContext(
                modelsDir = File(externalFilesDirectory.externalFilesDir(), ModelConfig.MODELS_DIR),
                depth = depth,
                isSd15CpuFallback = isSd15CpuFallback,
                utilityLookup = utilityLookup,
            )

        private data class PackVerificationContext(
            val modelsDir: File,
            val depth: ModelPackVerificationDepth,
            val isSd15CpuFallback: Boolean,
            val utilityLookup: QnnPackUtilityLookup,
        )

        private fun verifyAsset(
            context: PackVerificationContext,
            asset: LocalModelAsset,
            role: ModelPackRole,
        ): ModelPackMemberStatus {
            val qnnType = QnnPackResolution.resolveUtilityType(asset, context.utilityLookup)
            if (qnnType == null) {
                val verified = verifyPlainArtifacts(context.modelsDir, asset, context.depth)
                return ModelPackMemberStatus(
                    role = role,
                    fileName = asset.metadata.localFileName,
                    isVerifiedOnDisk = verified,
                    isSourceZipPresentOnDisk = false,
                    sourceZipSha256 = null,
                )
            }

            val artifactsVerified =
                QnnPackResolution.areArtifactsPresent(
                    modelsDir = context.modelsDir,
                    qnnType = qnnType,
                    isSd15CpuVariant = context.isSd15CpuFallback,
                )
            val readyZipSha =
                if (!artifactsVerified) {
                    findReadySourceZipSha(context, asset, qnnType)
                } else {
                    null
                }
            return ModelPackMemberStatus(
                role = role,
                fileName = asset.metadata.localFileName,
                isVerifiedOnDisk = artifactsVerified,
                isSourceZipPresentOnDisk = readyZipSha != null,
                sourceZipSha256 = readyZipSha,
            )
        }

        private data class ZipCandidate(
            val fileName: String,
            val sizeInBytes: Long,
            val sha256: String,
        )

        private fun findReadySourceZipSha(
            context: PackVerificationContext,
            asset: LocalModelAsset,
            qnnType: UtilityType,
        ): String? {
            val candidates =
                buildList {
                    if (qnnType == UtilityType.SD15_QNN_PACK && context.isSd15CpuFallback) {
                        val cpu = Sd15QnnPackCatalog.cpuMnnVariant
                        add(ZipCandidate(cpu.localZipFileName, cpu.sizeInBytes, cpu.sha256))
                    }
                    add(
                        ZipCandidate(
                            fileName = asset.metadata.localFileName,
                            sizeInBytes = asset.metadata.sizeInBytes,
                            sha256 = asset.metadata.sha256,
                        ),
                    )
                }.distinctBy { it.fileName.lowercase() }

            return candidates
                .firstOrNull { candidate ->
                    val tempFile = safeFile(context.modelsDir, "${candidate.fileName}${ModelConfig.TEMP_EXTENSION}")
                    !tempFile.exists() &&
                        verifyArtifact(
                            modelsDir = context.modelsDir,
                            localFileName = candidate.fileName,
                            expectedSizeInBytes = candidate.sizeInBytes,
                            expectedSha256 = candidate.sha256,
                            depth = ModelPackVerificationDepth.SHA256_INTEGRITY,
                        )
                }?.sha256
        }

        private fun verifyPlainArtifacts(
            modelsDir: File,
            asset: LocalModelAsset,
            depth: ModelPackVerificationDepth,
        ): Boolean =
            asset.metadata.requiredArtifacts().all { artifact ->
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
        ): Boolean =
            try {
                val file = safeFile(modelsDir, localFileName)
                if (!file.exists() || file.length() != expectedSizeInBytes) {
                    false
                } else {
                    when (depth) {
                        ModelPackVerificationDepth.SIZE_ON_DISK -> true
                        ModelPackVerificationDepth.SHA256_INTEGRITY ->
                            hashingPort.calculateSha256(file.absolutePath).equals(expectedSha256, ignoreCase = true)
                    }
                }
            } catch (_: Exception) {
                false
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

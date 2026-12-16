package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackMember
import com.browntowndev.enclave.domain.model.download.ModelPackMemberStatus
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.ModelPackVerificationDepth
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.QnnPackResolution
import com.browntowndev.enclave.domain.model.download.QnnPackUtilityLookup
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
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
                val context =
                    PackVerificationContext(
                        modelsDir = modelsDir,
                        depth = depth,
                        isSd15CpuFallback = isSd15CpuFallback,
                        utilityLookup = QnnPackResolution.buildUtilityLookup(pack.members.map { it.asset }),
                    )

                val memberStatuses =
                    pack.members.map { member ->
                        verifyPackMember(context, member)
                    }
                ModelPackCompleteness.fromMembers(
                    packId = pack.packId,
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

        override suspend fun verifyStandalonePresence(
            asset: LocalModelAsset,
            depth: ModelPackVerificationDepth,
        ): PackPresenceState =
            withContext(Dispatchers.IO) {
                val modelsDir = File(externalFilesDirectory.externalFilesDir(), ModelConfig.MODELS_DIR)
                val capabilities = capabilityPort.getCapabilities()
                val utilityLookup = QnnPackResolution.buildUtilityLookup(listOf(asset))
                val qnnType = QnnPackResolution.resolveUtilityType(asset, utilityLookup)
                val isSd15CpuFallback =
                    qnnType == UtilityType.SD15_QNN_PACK &&
                        capabilities.sd15NpuSupported == LocalImageGenTriState.NO &&
                        capabilities.sd15CpuSupported == LocalImageGenTriState.YES
                val context =
                    PackVerificationContext(
                        modelsDir = modelsDir,
                        depth = depth,
                        isSd15CpuFallback = isSd15CpuFallback,
                        utilityLookup = utilityLookup,
                    )
                val member =
                    ModelPackMember(
                        role = ModelPackRole.DIFFUSION,
                        asset = asset,
                    )
                val status = verifyPackMember(context, member)
                when {
                    status.isVerifiedOnDisk -> PackPresenceState.INSTALLED
                    status.isSourceZipPresentOnDisk -> PackPresenceState.ZIP_READY_TO_INSTALL
                    else -> PackPresenceState.NEEDS_DOWNLOAD
                }
            }

        private data class PackVerificationContext(
            val modelsDir: File,
            val depth: ModelPackVerificationDepth,
            val isSd15CpuFallback: Boolean,
            val utilityLookup: QnnPackUtilityLookup,
        )

        private fun verifyPackMember(
            context: PackVerificationContext,
            member: ModelPackMember,
        ): ModelPackMemberStatus {
            val qnnType = QnnPackResolution.resolveUtilityType(member.asset, context.utilityLookup)
            if (qnnType == null) {
                val verified = verifyPlainArtifacts(context.modelsDir, member, context.depth)
                return ModelPackMemberStatus(
                    role = member.role,
                    fileName = member.asset.metadata.localFileName,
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
                    findReadySourceZipSha(context, member, qnnType)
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

        private data class ZipCandidate(
            val fileName: String,
            val sizeInBytes: Long,
            val sha256: String,
        )

        private fun findReadySourceZipSha(
            context: PackVerificationContext,
            member: ModelPackMember,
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
                            fileName = member.asset.metadata.localFileName,
                            sizeInBytes = member.asset.metadata.sizeInBytes,
                            sha256 = member.asset.metadata.sha256,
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
            member: ModelPackMember,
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

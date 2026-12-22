package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.download.QnnModelDirectoryPort
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelFamily
import java.io.File

/**
 * Test-only [QnnModelDirectoryPort] fake (ENC-1024). Launch-dir resolution
 * mirrors the production parent-derivation with plain file joins against
 * non-existent test paths; artifact probes return the configured booleans,
 * except [hasImg2ImgCapability], which by default checks the real
 * `vae_encoder` sentinel files so temp-dir fixtures keep their meaning.
 */
class FakeQnnModelDirectoryPort : QnnModelDirectoryPort {
    var sd15QnnArtifactsPresent: Boolean = false
    var sdxlQnnArtifactsPresent: Boolean = false
    var juggernautXlQnnArtifactsPresent: Boolean = false
    var juggernautImageEditArtifactsPresent: Boolean = false
    var mnnArtifactsPresent: Boolean = false
    var img2ImgCapabilityOverride: Boolean? = null
    var areArtifactsPresentResult: Boolean = false

    override fun resolveQnnLaunchDir(
        storagePath: DownloadedModelPath,
        family: LocalImageGenerationModelFamily,
        relativePackSubdir: ModelFileName,
    ): DownloadedModelPath {
        val resolved = File(storagePath.raw)
        val modelsDir =
            when {
                resolved.isDirectory && resolved.name == relativePackSubdir.raw ->
                    resolved.parentFile?.absolutePath ?: resolved.absolutePath
                resolved.isDirectory -> resolved.absolutePath
                else -> resolved.parentFile?.absolutePath ?: resolved.absolutePath
            }
        return DownloadedModelPath(File(modelsDir, relativePackSubdir.raw).absolutePath)
    }

    override fun resolveMnnLaunchDirForFile(filePath: DownloadedModelPath): DownloadedModelPath {
        val parent = File(filePath.raw).parentFile?.absolutePath ?: filePath.raw
        val nested = File(parent, SD15_CPU_SUBDIR)
        return DownloadedModelPath(nested.absolutePath)
    }

    override fun hasSd15QnnArtifacts(dir: DownloadedModelPath): Boolean = sd15QnnArtifactsPresent

    override fun hasSdxlQnnArtifacts(dir: DownloadedModelPath): Boolean = sdxlQnnArtifactsPresent

    override fun hasJuggernautXlQnnArtifacts(dir: DownloadedModelPath): Boolean =
        juggernautXlQnnArtifactsPresent

    override fun hasJuggernautImageEditArtifacts(dir: DownloadedModelPath): Boolean =
        juggernautImageEditArtifactsPresent

    override fun hasMnnArtifacts(dir: DownloadedModelPath): Boolean = mnnArtifactsPresent

    override fun hasImg2ImgCapability(dir: DownloadedModelPath): Boolean =
        img2ImgCapabilityOverride
            ?: (
                File(dir.raw, "vae_encoder.bin").isFile ||
                    File(dir.raw, "vae_encoder.mnn").isFile
            )

    override fun areArtifactsPresent(
        modelsDir: ModelDownloadDir,
        qnnType: UtilityType,
        isSd15CpuVariant: Boolean,
    ): Boolean = areArtifactsPresentResult

    private companion object {
        const val SD15_CPU_SUBDIR = "sd15-cpu"
    }
}

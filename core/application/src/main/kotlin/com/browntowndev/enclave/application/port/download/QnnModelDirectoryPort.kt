package com.browntowndev.enclave.application.port.download

import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelFamily

/**
 * Resolves on-disk QNN/MNN package directories and probes extracted pack
 * artifacts (ENC-1024). All filesystem path math lives behind this port
 * in infrastructure; application code passes the typed handles opaquely and
 * never joins or slices raw path strings.
 */
interface QnnModelDirectoryPort {
    /**
     * Resolves the directory passed to the native QNN backend (artifact
     * folder, not pack root). [storagePath] may be a catalog sentinel file,
     * a pack root, or an extracted artifact directory.
     */
    fun resolveQnnLaunchDir(
        storagePath: DownloadedModelPath,
        family: LocalImageGenerationModelFamily,
        relativePackSubdir: ModelFileName,
    ): DownloadedModelPath

    /** Resolves the CPU/MNN launch dir for a downloaded model file path. */
    fun resolveMnnLaunchDirForFile(filePath: DownloadedModelPath): DownloadedModelPath

    fun hasSd15QnnArtifacts(dir: DownloadedModelPath): Boolean

    fun hasSdxlQnnArtifacts(dir: DownloadedModelPath): Boolean

    fun hasJuggernautXlQnnArtifacts(dir: DownloadedModelPath): Boolean

    fun hasJuggernautImageEditArtifacts(dir: DownloadedModelPath): Boolean

    fun hasMnnArtifacts(dir: DownloadedModelPath): Boolean

    fun hasImg2ImgCapability(dir: DownloadedModelPath): Boolean

    /** Whether the extracted artifacts for [qnnType] are present under [modelsDir]. */
    fun areArtifactsPresent(
        modelsDir: ModelDownloadDir,
        qnnType: UtilityType,
        isSd15CpuVariant: Boolean,
    ): Boolean
}

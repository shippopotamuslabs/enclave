package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelFamily
import java.io.File

/**
 * Resolves on-disk directories for QNN / MNN packages relative to the catalog download folder
 * (parent of the verified GGUF sentinel file).
 */
// ENC-943 (TooManyFunctions, 17 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
object LocalImageGenerationPaths {
    const val SD15_QNN_SUBDIR = "sd15-qnn"
    const val SD15_CPU_SUBDIR = "sd15-cpu"
    const val SDXL_QNN_SUBDIR = "sdxl-qnn"
    const val JUGGERNAUT_XL_QNN_SUBDIR = "juggernaut-qnn"

    fun resolveQnnModelDir(downloadedModelParentDir: String, relativeModelDir: String = SD15_QNN_SUBDIR): String =
        resolveQnnLaunchDir(
            resolvedStoragePath = downloadedModelParentDir,
            family = LocalImageGenerationModelFamily.SD15,
            relativePackSubdir = relativeModelDir,
        )

    fun resolveSdxlQnnModelDir(downloadedModelParentDir: String): String =
        resolveQnnLaunchDir(
            resolvedStoragePath = downloadedModelParentDir,
            family = LocalImageGenerationModelFamily.SDXL,
            relativePackSubdir = SDXL_QNN_SUBDIR,
        )

    /**
     * Resolves the directory passed to the native QNN backend (artifact folder, not pack root).
     *
     * [resolvedStoragePath] may be a catalog sentinel file, a pack root (`sdxl-qnn`), or an
     * extracted artifact directory.
     */
    fun resolveQnnLaunchDir(
        resolvedStoragePath: String,
        family: LocalImageGenerationModelFamily,
        relativePackSubdir: String,
    ): String {
        val requiredFiles = qnnRequiredFiles(family)
        val resolved = File(resolvedStoragePath)
        if (resolved.isDirectory) {
            qnnArtifactsDir(resolved, requiredFiles)?.let { return it.absolutePath }
        }
        val modelsDir =
            when {
                resolved.isDirectory && resolved.name == relativePackSubdir ->
                    resolved.parentFile?.absolutePath ?: resolved.absolutePath
                resolved.isDirectory -> resolved.absolutePath
                else -> resolved.parentFile?.absolutePath ?: resolved.absolutePath
            }
        val packRoot = File(modelsDir, relativePackSubdir)
        return qnnArtifactsDir(packRoot, requiredFiles)?.absolutePath ?: packRoot.absolutePath
    }

    private fun qnnRequiredFiles(family: LocalImageGenerationModelFamily): List<String> =
        when (family) {
            LocalImageGenerationModelFamily.SDXL -> REQUIRED_SDXL_QNN_FILES
            LocalImageGenerationModelFamily.SD15 -> REQUIRED_SD15_QNN_FILES
        }

    /** Resolves the CPU/MNN launch dir for a downloaded model *file* path (parent derivation included). */
    fun resolveMnnModelDirForFile(resolvedFilePath: String): String =
        resolveMnnModelDir(File(resolvedFilePath).parentFile?.absolutePath ?: resolvedFilePath)

    fun resolveMnnModelDir(downloadedModelParentDir: String): String =
        resolveSubdirOrParent(downloadedModelParentDir, SD15_CPU_SUBDIR, ::hasMnnArtifacts)

    /** SD 1.5 QNN packs ship `clip_v2.mnn` and single text-encoder bins. */
    fun hasSd15QnnArtifacts(dir: File): Boolean =
        qnnArtifactsDir(dir, REQUIRED_SD15_QNN_FILES) != null

    /**
     * SDXL QNN packs ship dual CLIP weights (`clip.mnn`, `clip_2.mnn`) plus paired embedding bins.
     * The native backend uses `clip.mnn` as the launch sentinel for this layout.
     */
    fun hasSdxlQnnArtifacts(dir: File): Boolean =
        qnnArtifactsDir(dir, REQUIRED_SDXL_QNN_FILES) != null

    fun hasJuggernautXlQnnArtifacts(dir: File): Boolean =
        qnnArtifactsDir(dir, REQUIRED_SDXL_QNN_FILES) != null

    /**
     * Juggernaut XL serves [ModelType.IMAGE_EDIT], which requires both the base SDXL QNN files and
     * an img2img encoder (`vae_encoder.bin`) under the resolved launch directory.
     */
    fun hasJuggernautImageEditArtifacts(packDir: File): Boolean {
        if (!hasJuggernautXlQnnArtifacts(packDir)) return false
        val launchDir =
            resolveQnnLaunchDir(
                resolvedStoragePath = packDir.absolutePath,
                family = LocalImageGenerationModelFamily.SDXL,
                relativePackSubdir = JUGGERNAUT_XL_QNN_SUBDIR,
            )
        return hasImg2ImgCapability(File(launchDir))
    }

    @Deprecated(
        message = "Use hasSd15QnnArtifacts or hasSdxlQnnArtifacts for pack-specific checks.",
        replaceWith = ReplaceWith("hasSd15QnnArtifacts(dir)"),
    )
    fun hasQnnArtifacts(dir: File): Boolean = hasSd15QnnArtifacts(dir)

    /**
     * CPU packs ship either `clip.mnn` (built-in embeddings) or `clip_v2.mnn` plus external
     * token/pos embedding bins (xororz / Local Dream layout).
     */
    fun hasMnnArtifacts(dir: File): Boolean =
        REQUIRED_MNN_FILES.all { File(dir, it).isFile } &&
            (
                File(dir, "clip.mnn").isFile ||
                    (
                        File(dir, "clip_v2.mnn").isFile &&
                            File(dir, "token_emb.bin").isFile &&
                            File(dir, "pos_emb.bin").isFile
                    )
            )

    val OPTIONAL_IMG2IMG_QNN_FILES: List<String> = listOf("vae_encoder.bin")

    val OPTIONAL_IMG2IMG_MNN_FILES: List<String> = listOf("vae_encoder.mnn")

    fun hasImg2ImgCapability(dir: File): Boolean =
        OPTIONAL_IMG2IMG_QNN_FILES.all { File(dir, it).isFile } ||
            OPTIONAL_IMG2IMG_MNN_FILES.all { File(dir, it).isFile }

    val REQUIRED_SD15_QNN_FILES: List<String> =
        listOf(
            "clip_v2.mnn",
            "token_emb.bin",
            "pos_emb.bin",
            "unet.bin",
            "vae_decoder.bin",
            "tokenizer.json",
        )

    val REQUIRED_SDXL_QNN_FILES: List<String> =
        listOf(
            "clip.mnn",
            "clip_2.mnn",
            "token_emb.bin",
            "token_emb_2.bin",
            "pos_emb.bin",
            "pos_emb_2.bin",
            "unet.bin",
            "vae_decoder.bin",
            "tokenizer.json",
        )

    private fun resolveSubdirOrParent(
        parentPath: String,
        subdirName: String,
        predicate: (File) -> Boolean,
    ): String {
        val parent = File(parentPath)
        val nested = File(parent, subdirName)
        return when {
            predicate(nested) -> nested.absolutePath
            predicate(parent) -> parent.absolutePath
            else -> nested.absolutePath
        }
    }

    private fun qnnArtifactsDir(
        dir: File,
        requiredFiles: List<String>,
    ): File? {
        if (hasRequiredFiles(dir, requiredFiles)) {
            return dir
        }
        return dir
            .listFiles()
            ?.filter { it.isDirectory && it.name != "__MACOSX" }
            ?.sortedBy { it.name }
            ?.firstOrNull { hasRequiredFiles(it, requiredFiles) }
    }

    private fun hasRequiredFiles(
        dir: File,
        fileNames: List<String>,
    ): Boolean = fileNames.all { File(dir, it).isFile }

    private val REQUIRED_MNN_FILES =
        listOf(
            "unet.mnn",
            "vae_decoder.mnn",
            "tokenizer.json",
        )

    /**
     * Whether the extracted artifacts for [qnnType] are present under [modelsDir]
     * (moved from domain `QnnPackResolution` in ENC-1024; disk probing is
     * infrastructure-only now).
     */
    fun areArtifactsPresent(
        modelsDir: File,
        qnnType: UtilityType,
        isSd15CpuVariant: Boolean,
    ): Boolean =
        when (qnnType) {
            UtilityType.SD15_QNN_PACK ->
                if (isSd15CpuVariant) {
                    hasMnnArtifacts(File(modelsDir, SD15_CPU_SUBDIR))
                } else {
                    hasSd15QnnArtifacts(File(modelsDir, SD15_QNN_SUBDIR))
                }
            UtilityType.SDXL_QNN_PACK ->
                hasSdxlQnnArtifacts(File(modelsDir, SDXL_QNN_SUBDIR))
            UtilityType.JUGGERNAUT_XL_QNN_PACK ->
                hasJuggernautImageEditArtifacts(File(modelsDir, JUGGERNAUT_XL_QNN_SUBDIR))
            else -> false
        }
}

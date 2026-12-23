package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.QnnModelDirectoryPort
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelFamily
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [QnnModelDirectoryPort] backed by [LocalImageGenerationPaths]; the only
 * place application-facing typed handles are unwrapped to `java.io.File`
 * (ENC-1024).
 */
@Singleton
class QnnModelDirectoryImpl
    @Inject
    constructor() : QnnModelDirectoryPort {
        override fun resolveQnnLaunchDir(
            storagePath: DownloadedModelPath,
            family: LocalImageGenerationModelFamily,
            relativePackSubdir: ModelFileName,
        ): DownloadedModelPath =
            DownloadedModelPath(
                LocalImageGenerationPaths.resolveQnnLaunchDir(
                    resolvedStoragePath = storagePath.raw,
                    family = family,
                    relativePackSubdir = relativePackSubdir.raw,
                ),
            )

        override fun resolveMnnLaunchDirForFile(filePath: DownloadedModelPath): DownloadedModelPath =
            DownloadedModelPath(LocalImageGenerationPaths.resolveMnnModelDirForFile(filePath.raw))

        override fun hasSd15QnnArtifacts(dir: DownloadedModelPath): Boolean =
            LocalImageGenerationPaths.hasSd15QnnArtifacts(File(dir.raw))

        override fun hasSdxlQnnArtifacts(dir: DownloadedModelPath): Boolean =
            LocalImageGenerationPaths.hasSdxlQnnArtifacts(File(dir.raw))

        override fun hasJuggernautXlQnnArtifacts(dir: DownloadedModelPath): Boolean =
            LocalImageGenerationPaths.hasJuggernautXlQnnArtifacts(File(dir.raw))

        override fun hasJuggernautImageEditArtifacts(dir: DownloadedModelPath): Boolean =
            LocalImageGenerationPaths.hasJuggernautImageEditArtifacts(File(dir.raw))

        override fun hasMnnArtifacts(dir: DownloadedModelPath): Boolean =
            LocalImageGenerationPaths.hasMnnArtifacts(File(dir.raw))

        override fun hasImg2ImgCapability(dir: DownloadedModelPath): Boolean =
            LocalImageGenerationPaths.hasImg2ImgCapability(File(dir.raw))

        override fun areArtifactsPresent(
            modelsDir: ModelDownloadDir,
            qnnType: UtilityType,
            isSd15CpuVariant: Boolean,
        ): Boolean =
            LocalImageGenerationPaths.areArtifactsPresent(
                modelsDir = File(modelsDir.raw),
                qnnType = qnnType,
                isSd15CpuVariant = isSd15CpuVariant,
            )
    }

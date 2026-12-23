package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Characterization for the production [QnnModelDirectoryImpl] port (ENC-1024):
 * the MNN parent-derivation edge cases formerly pinned through the domain
 * object, plus the `areArtifactsPresent` probe moved out of domain
 * `QnnPackResolution`.
 */
class QnnModelDirectoryImplTest {
    private val directories = QnnModelDirectoryImpl()

    @TempDir
    lateinit var tempDir: File

    @Test
    fun `resolveMnnLaunchDirForFile model file at filesystem root resolves under root`() {
        val launchDir =
            directories.resolveMnnLaunchDirForFile(DownloadedModelPath("/stable-diffusion-v1-5-Q4_0.gguf"))

        assertEquals("/sd15-cpu", launchDir.raw)
    }

    @Test
    fun `resolveMnnModelDirForFile bare file name falls back to the file path as parent`() {
        // The typed handle now rejects bare names, so the fallback is pinned
        // at the string layer the port delegates to.
        val launchDir =
            LocalImageGenerationPaths.resolveMnnModelDirForFile("stable-diffusion-v1-5-Q4_0.gguf")

        assertEquals(
            File("stable-diffusion-v1-5-Q4_0.gguf/sd15-cpu").absolutePath,
            launchDir,
        )
    }

    @Test
    fun `resolveMnnLaunchDirForFile nested absolute path resolves beside the model file`() {
        val launchDir =
            directories.resolveMnnLaunchDirForFile(
                DownloadedModelPath("/data/files/models/stable-diffusion-v1-5-Q4_0.gguf"),
            )

        assertEquals("/data/files/models/sd15-cpu", launchDir.raw)
    }

    @Test
    fun `areArtifactsPresent checks expected directory for each QNN pack type`() {
        val cpuVariant = Sd15QnnPackCatalog.cpuMnnVariant
        assertTrue(cpuVariant.isCpuMnn)

        val modelsDir = ModelDownloadDir(tempDir.absolutePath)
        val cpuDir = File(tempDir, LocalImageGenerationPaths.SD15_CPU_SUBDIR).apply { mkdirs() }
        assertFalse(
            directories.areArtifactsPresent(modelsDir, UtilityType.SD15_QNN_PACK, isSd15CpuVariant = true),
        )
        listOf("clip.mnn", "unet.mnn", "vae_decoder.mnn", "tokenizer.json").forEach { name ->
            File(cpuDir, name).writeText("x")
        }
        assertTrue(
            directories.areArtifactsPresent(modelsDir, UtilityType.SD15_QNN_PACK, isSd15CpuVariant = true),
        )

        val sdxlDir = File(tempDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR).apply { mkdirs() }
        LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { File(sdxlDir, it).writeText("x") }
        assertTrue(
            directories.areArtifactsPresent(modelsDir, UtilityType.SDXL_QNN_PACK, isSd15CpuVariant = false),
        )
    }
}

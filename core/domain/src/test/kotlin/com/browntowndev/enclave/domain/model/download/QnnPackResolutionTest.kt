package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationPaths
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class QnnPackResolutionTest {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun `resolveUtilityType uses asset metadata, lookup map, and canonical catalog fallback`() {
        val sd15 = ModelPackTestFixtures.sd15QnnPackUtilityAsset()
        val nonQnn = ModelPackTestFixtures.whisperAsset()
        assertEquals(UtilityType.SD15_QNN_PACK, QnnPackResolution.resolveUtilityType(sd15))
        assertNull(QnnPackResolution.resolveUtilityType(nonQnn))

        val lookupSource = ModelPackTestFixtures.sdxlQnnPackUtilityAsset()
        val lookup = QnnPackResolution.buildUtilityLookup(listOf(lookupSource, nonQnn))
        val untypedMatchingSha =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("untyped"),
                        huggingFaceModelName = "hf/sdxl",
                        remoteFileName = "other.zip",
                        localFileName = "other.zip",
                        sha256 = lookupSource.metadata.sha256,
                        sizeInBytes = 100L,
                        modelFileFormat = ModelFileFormat.BIN,
                        utilityType = null,
                    ),
                configurations = emptyList(),
            )
        assertEquals(UtilityType.SDXL_QNN_PACK, QnnPackResolution.resolveUtilityType(untypedMatchingSha, lookup))

        val catalogFallbackJuggernaut =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("jugg"),
                        huggingFaceModelName = "hf/jugg",
                        remoteFileName = ModelPackTestFixtures.JUGGERNAUT_QNN_PACK_FILE,
                        localFileName = ModelPackTestFixtures.JUGGERNAUT_QNN_PACK_FILE,
                        sha256 = ModelPackTestFixtures.JUGGERNAUT_QNN_PACK_SHA,
                        sizeInBytes = 100L,
                        modelFileFormat = ModelFileFormat.BIN,
                        utilityType = null,
                    ),
                configurations = emptyList(),
            )
        assertEquals(
            UtilityType.JUGGERNAUT_XL_QNN_PACK,
            QnnPackResolution.resolveUtilityType(catalogFallbackJuggernaut),
        )
    }

    @Test
    fun `areArtifactsPresent checks expected directory for each QNN pack type`() {
        val cpuVariant = Sd15QnnPackCatalog.cpuMnnVariant
        assertTrue(cpuVariant.isCpuMnn)

        val cpuDir = File(tempDir, LocalImageGenerationPaths.SD15_CPU_SUBDIR).apply { mkdirs() }
        assertFalse(QnnPackResolution.areArtifactsPresent(tempDir, UtilityType.SD15_QNN_PACK, isSd15CpuVariant = true))
        listOf("clip.mnn", "unet.mnn", "vae_decoder.mnn", "tokenizer.json").forEach { name ->
            File(cpuDir, name).writeText("x")
        }
        assertTrue(QnnPackResolution.areArtifactsPresent(tempDir, UtilityType.SD15_QNN_PACK, isSd15CpuVariant = true))

        val sdxlDir = File(tempDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR).apply { mkdirs() }
        LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { File(sdxlDir, it).writeText("x") }
        assertTrue(QnnPackResolution.areArtifactsPresent(tempDir, UtilityType.SDXL_QNN_PACK, isSd15CpuVariant = false))
    }
}

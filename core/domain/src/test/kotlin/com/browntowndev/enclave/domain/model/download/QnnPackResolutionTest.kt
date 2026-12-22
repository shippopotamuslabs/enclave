package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class QnnPackResolutionTest {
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
}

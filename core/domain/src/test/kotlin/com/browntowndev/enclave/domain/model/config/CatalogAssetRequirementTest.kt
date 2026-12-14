package com.browntowndev.enclave.domain.model.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CatalogAssetRequirementTest {
    @Test
    fun `isEssentialUtility classifies every UtilityType explicitly`() {
        val essentialTypes =
            setOf(
                UtilityType.WHISPER,
                UtilityType.ONNX,
                UtilityType.ONNX_MODEL,
                UtilityType.ONNX_VOCAB,
                UtilityType.TITLE_GENERATOR_ENCODER,
                UtilityType.TITLE_GENERATOR_DECODER,
                UtilityType.TITLE_GENERATOR_TOKENIZER,
            )
        val optionalTypes =
            setOf(
                UtilityType.FLUX2_VAE,
                UtilityType.QWEN3_TEXT_ENCODER,
                UtilityType.SD15_QNN_PACK,
                UtilityType.SDXL_QNN_PACK,
                UtilityType.JUGGERNAUT_XL_QNN_PACK,
            )

        assertEquals(UtilityType.entries.toSet(), essentialTypes + optionalTypes)
        essentialTypes.forEach { assertTrue(it.isEssentialUtility, "Expected $it to be essential") }
        optionalTypes.forEach { assertFalse(it.isEssentialUtility, "Expected $it to be optional") }
    }

    @Test
    fun `defaultForAsset derives requirement from utilityType`() {
        assertEquals(CatalogAssetRequirement.OPTIONAL, CatalogAssetRequirement.defaultForAsset(null))
        UtilityType.entries.forEach { utilityType ->
            val expected =
                if (utilityType.isEssentialUtility) {
                    CatalogAssetRequirement.ESSENTIAL
                } else {
                    CatalogAssetRequirement.OPTIONAL
                }
            assertEquals(expected, CatalogAssetRequirement.defaultForAsset(utilityType))
        }
    }

    @Test
    fun `defaultForPack returns optional`() {
        assertEquals(CatalogAssetRequirement.OPTIONAL, CatalogAssetRequirement.defaultForPack())
    }

    @Test
    fun `fromApiValue parses exact wire values and rejects unknown`() {
        assertEquals(CatalogAssetRequirement.ESSENTIAL, CatalogAssetRequirement.fromApiValue("essential"))
        assertEquals(CatalogAssetRequirement.OPTIONAL, CatalogAssetRequirement.fromApiValue("optional"))
        assertNull(CatalogAssetRequirement.fromApiValue("ESSENTIAL"))
        assertNull(CatalogAssetRequirement.fromApiValue("OPTIONAL"))
        assertNull(CatalogAssetRequirement.fromApiValue(null))
        assertNull(CatalogAssetRequirement.fromApiValue(""))
        assertNull(CatalogAssetRequirement.fromApiValue("required"))
    }
}

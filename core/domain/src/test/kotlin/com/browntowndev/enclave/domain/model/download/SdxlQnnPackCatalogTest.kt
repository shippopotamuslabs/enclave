package com.browntowndev.enclave.domain.model.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SdxlQnnPackCatalogTest {
    @Test
    fun `defaultVariant returns correct metadata`() {
        val variant = SdxlQnnPackCatalog.defaultVariant()
        assertEquals("realvis_xl_v5_dmd2_qnn2.28_8gen3.zip", variant.zipFileName)
        assertEquals("c0fcb6dfc0f036a9bc3904e42c6961d57a749fc1f57c34394c770b5754ae824c", variant.sha256)
        assertEquals(3_504_486_107L, variant.sizeInBytes)
    }

    @Test
    fun `allVariants includes defaultVariant`() {
        val all = SdxlQnnPackCatalog.allVariants()
        assertEquals(1, all.size)
        assertEquals(SdxlQnnPackCatalog.defaultVariant(), all.first())
    }

    @Test
    fun `findBySha256 resolves correctly`() {
        val resolved = SdxlQnnPackCatalog.findBySha256("c0fcb6dfc0f036a9bc3904e42c6961d57a749fc1f57c34394c770b5754ae824c")
        assertNotNull(resolved)
        assertEquals("realvis_xl_v5_dmd2_qnn2.28_8gen3.zip", resolved?.zipFileName)

        val invalid = SdxlQnnPackCatalog.findBySha256("invalid_sha")
        assertNull(invalid)
    }
}

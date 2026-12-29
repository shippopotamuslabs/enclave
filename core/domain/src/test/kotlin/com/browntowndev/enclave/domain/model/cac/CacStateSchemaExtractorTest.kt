package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacStateSchemaExtractorTest {
    @Test
    fun extract_validBlockReturnsTypedSchema() {
        val html =
            "<html><head><script type=\"application/json\" data-cac-state-schema>" +
                "{\"version\":2,\"keys\":{\"met\":{\"type\":\"boolean\",\"default\":false}," +
                "\"level\":{\"type\":\"number\",\"default\":1}}}</script></head></html>"

        val found = CacStateSchemaExtractor.extract(html) as CacStateSchemaExtraction.Found

        assertEquals(2, found.schema.version)
        assertEquals(CacStateKeyType.BOOLEAN, found.schema.keys["met"]?.type)
        assertEquals(CacStateKeyType.NUMBER, found.schema.keys["level"]?.type)
        assertTrue(found.schema.keys["met"]?.hasDefault == true)
        assertTrue(found.blockJson.startsWith("{\"version\":2"))
    }

    @Test
    fun extract_absentWhenNoBlock() {
        assertEquals(CacStateSchemaExtraction.Absent, CacStateSchemaExtractor.extract("<html><body>x</body></html>"))
    }

    @Test
    fun extract_duplicateBlocksAreInvalid() {
        val block = "<script type=\"application/json\" data-cac-state-schema>{\"version\":1,\"keys\":{}}</script>"
        val invalid = CacStateSchemaExtractor.extract(block + block) as CacStateSchemaExtraction.Invalid
        assertEquals(CacStateSchemaFailure.MULTIPLE_BLOCKS, invalid.reason)
    }

    @Test
    fun extract_malformedJsonIsInvalid() {
        val html = "<script data-cac-state-schema>{oops</script>"
        val invalid = CacStateSchemaExtractor.extract(html) as CacStateSchemaExtraction.Invalid
        assertEquals(CacStateSchemaFailure.MALFORMED_JSON, invalid.reason)
    }

    @Test
    fun extract_unknownKeyTypeIsInvalid() {
        val html =
            "<script data-cac-state-schema>{\"version\":1,\"keys\":{\"when\":{\"type\":\"date\"}}}</script>"
        val invalid = CacStateSchemaExtractor.extract(html) as CacStateSchemaExtraction.Invalid
        assertEquals(CacStateSchemaFailure.UNKNOWN_KEY_TYPE, invalid.reason)
    }

    @Test
    fun extract_forbiddenKeyIsInvalid() {
        val html =
            "<script data-cac-state-schema>{\"version\":1,\"keys\":{\"__proto__\":{\"type\":\"string\"}}}</script>"
        val invalid = CacStateSchemaExtractor.extract(html) as CacStateSchemaExtraction.Invalid
        assertEquals(CacStateSchemaFailure.FORBIDDEN_KEY, invalid.reason)
    }

    @Test
    fun extract_defaultTypeMismatchIsInvalidShape() {
        val html =
            "<script data-cac-state-schema>{\"version\":1,\"keys\":{\"n\":{\"type\":\"number\",\"default\":\"x\"}}}</script>"
        val invalid = CacStateSchemaExtractor.extract(html) as CacStateSchemaExtraction.Invalid
        assertEquals(CacStateSchemaFailure.INVALID_SHAPE, invalid.reason)
    }
}

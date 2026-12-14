package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MediaResultParserTest {
    @Test
    fun `parse returns Parsed for media payload with asset arrays`() {
        val json =
            """
            {
              "asset_uris": ["file:///a.png", "file:///b.png"],
              "asset_ids": ["id-a", "id-b"],
              "asset_types": ["image", "image"],
              "asset_prompts": ["a cat", "a dog"]
            }
            """.trimIndent()

        val outcome = MediaResultParser.parse(json)
        val parsed = outcome as ParseOutcome.Parsed
        assertEquals(listOf("file:///a.png", "file:///b.png"), parsed.value.uris)
        assertEquals(listOf("id-a", "id-b"), parsed.value.ids)
        assertEquals(listOf("image", "image"), parsed.value.types)
        assertEquals(listOf("a cat", "a dog"), parsed.value.prompts)
    }

    @Test
    fun `parse falls back to media_type and prompt scalars`() {
        val json = """{"asset_uris":["file:///a.png"],"media_type":"image","prompt":"a cat"}"""

        val outcome = MediaResultParser.parse(json)
        val parsed = outcome as ParseOutcome.Parsed
        assertEquals(listOf("file:///a.png"), parsed.value.uris)
        assertEquals(listOf("image"), parsed.value.types)
        assertEquals(listOf("a cat"), parsed.value.prompts)
    }

    @Test
    fun `parse returns NotThisFormat for web search shaped payload`() {
        val json = """{"results":[{"title":"Example","url":"https://example.com","content":"c"}]}"""
        assertEquals(ParseOutcome.NotThisFormat, MediaResultParser.parse(json))
    }

    @Test
    fun `parse returns NotThisFormat for blank payload`() {
        assertEquals(ParseOutcome.NotThisFormat, MediaResultParser.parse(""))
    }

    @Test
    fun `parse returns Malformed when asset_uris has unexpected shape`() {
        val json = """{"asset_uris":"file:///a.png"}"""
        val outcome = MediaResultParser.parse(json)
        val malformed = outcome as ParseOutcome.Malformed
        assertEquals("media fields have unexpected shape", malformed.reason)
    }

    @Test
    fun `parse returns Malformed for corrupt-but-complete media payload`() {
        val json = """{"asset_uris":[{"nested":"object"}],"asset_ids":["id-a"]}"""
        val outcome = MediaResultParser.parse(json)
        val malformed = outcome as ParseOutcome.Malformed
        assertEquals("media fields have unexpected shape", malformed.reason)
    }

    @Test
    fun `parse returns Malformed for invalid JSON`() {
        val outcome = MediaResultParser.parse("{not json")
        val malformed = outcome as ParseOutcome.Malformed
        assertEquals("invalid JSON payload", malformed.reason)
    }
}

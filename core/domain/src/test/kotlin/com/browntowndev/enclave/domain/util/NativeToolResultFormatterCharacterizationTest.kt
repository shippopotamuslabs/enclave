package com.browntowndev.enclave.domain.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * ENC-934 characterization pins for [NativeToolResultFormatter.truncateToolResult]
 * written before extracting helpers, so the refactor must preserve these
 * exact edge behaviors. Only scenarios not already pinned by
 * [NativeToolResultFormatterTest] or [NativeToolResultFormatterExtendedTest]
 * are kept here.
 */
@Tag("characterization")
class NativeToolResultFormatterCharacterizationTest {
    @Test
    fun `characterization available exactly zero returns error json`() {
        val result =
            NativeToolResultFormatter.truncateToolResult(
                NativeToolResultFormatter.TruncateInput(
                    resultJson = """{"results":[{"content":"x"}]}""",
                    contextWindowTokens = 1000,
                    estimatedUsedTokens = 900,
                    bufferTokens = 100,
                ),
            )
        assertEquals("""{"error": "cannot read page, context window too full"}""", result)
    }

    @Test
    fun `characterization missing results key returns input verbatim`() {
        val input = """{"data":[{"content":"hello"}]}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                NativeToolResultFormatter.TruncateInput(
                    resultJson = input,
                    contextWindowTokens = 1000,
                    estimatedUsedTokens = 0,
                    bufferTokens = 100,
                ),
            )
        assertEquals(input, result)
    }

    @Test
    fun `characterization non-object json falls back to degraded truncation`() {
        val input = "\"" + "y".repeat(8000) + "\""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                NativeToolResultFormatter.TruncateInput(
                    resultJson = input,
                    contextWindowTokens = 1000,
                    estimatedUsedTokens = 800,
                    bufferTokens = 100,
                ),
            )
        // degraded: available 100 tokens -> maxChars 400
        assertEquals(400 + "... (truncated for context)".length, result.length)
        assertTrue(result.endsWith("... (truncated for context)"))
    }

    @Test
    fun `characterization missing content and raw_content fields leave item untouched`() {
        val input = """{"results":[{"title":"Only title","url":"https://example.com"}]}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                NativeToolResultFormatter.TruncateInput(
                    resultJson = input,
                    contextWindowTokens = 500,
                    estimatedUsedTokens = 400,
                    bufferTokens = 50,
                ),
            )
        assertEquals(input, result)
    }

    @Test
    fun `characterization preserves sibling top-level keys when truncated`() {
        val longContent = "A".repeat(8000)
        val resultJson = """{"query":"q","results":[{"content":"$longContent"}],"total":1}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                NativeToolResultFormatter.TruncateInput(
                    resultJson = resultJson,
                    contextWindowTokens = 1000,
                    estimatedUsedTokens = 800,
                    bufferTokens = 100,
                    tokenCounter = LengthTokenCounter,
                    modelId = "test-model",
                ),
            )
        val payload = Json.parseToJsonElement(result).jsonObject
        assertEquals("q", payload["query"]!!.jsonPrimitive.content)
        assertEquals("1", payload["total"]!!.jsonPrimitive.content)
        assertTrue(
            payload["results"]!!
                .jsonArray[0]
                .jsonObject["content"]!!
                .jsonPrimitive.content
                .endsWith("... (truncated for context)"),
        )
    }
}

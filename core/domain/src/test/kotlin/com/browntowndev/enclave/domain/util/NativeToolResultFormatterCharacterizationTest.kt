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
 * exact edge behaviors.
 */
@Tag("characterization")
class NativeToolResultFormatterCharacterizationTest {
    private object OneCharOneToken : TokenCounter {
        override fun countTokens(
            text: String,
            modelName: String?,
        ): Int = text.length
    }

    @Test
    fun `characterization available exactly zero returns error json`() {
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = """{"results":[{"content":"x"}]}""",
                contextWindowTokens = 1000,
                estimatedUsedTokens = 900,
                bufferTokens = 100,
            )
        assertEquals("""{"error": "cannot read page, context window too full"}""", result)
    }

    @Test
    fun `characterization missing results key returns input verbatim`() {
        val input = """{"data":[{"content":"hello"}]}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = input,
                contextWindowTokens = 1000,
                estimatedUsedTokens = 0,
                bufferTokens = 100,
            )
        assertEquals(input, result)
    }

    @Test
    fun `characterization empty results returns input verbatim`() {
        val input = """{"results": []}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = input,
                contextWindowTokens = 1000,
                estimatedUsedTokens = 0,
                bufferTokens = 100,
            )
        assertEquals(input, result)
    }

    @Test
    fun `characterization non-object json falls back to degraded truncation`() {
        val input = "\"" + "y".repeat(8000) + "\""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = input,
                contextWindowTokens = 1000,
                estimatedUsedTokens = 800,
                bufferTokens = 100,
            )
        // degraded: available 100 tokens -> maxChars 400
        assertEquals(400 + "... (truncated for context)".length, result.length)
        assertTrue(result.endsWith("... (truncated for context)"))
    }

    @Test
    fun `characterization degraded invalid json within budget returns input unchanged`() {
        val input = "not json at all"
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = input,
                contextWindowTokens = 4096,
                estimatedUsedTokens = 100,
                bufferTokens = 100,
            )
        assertEquals(input, result)
    }

    @Test
    fun `characterization exact truncated length at char budget without modelId`() {
        val longContent = "A".repeat(8000)
        val resultJson = """{"results":[{"content":"$longContent","title":"T"}]}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = resultJson,
                contextWindowTokens = 1000,
                estimatedUsedTokens = 800,
                bufferTokens = 100,
            )
        val item = Json.parseToJsonElement(result).jsonObject["results"]!!.jsonArray[0].jsonObject
        val content = item["content"]!!.jsonPrimitive.content
        // available 100 tokens, 1 result -> maxCharsPerResult = 400
        assertEquals(400 + "... (truncated for context)".length, content.length)
        assertEquals("T", item["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun `characterization floor budgets keep tiny per-result slice at 100 chars`() {
        val resultJson = """{"results":[{"content":"${"A".repeat(1000)}"},{"content":"${"B".repeat(1000)}"}]}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = resultJson,
                contextWindowTokens = 500,
                estimatedUsedTokens = 400,
                bufferTokens = 50,
            )
        val results = Json.parseToJsonElement(result).jsonObject["results"]!!.jsonArray
        // available 50, /2 = 25 tokens -> maxChars = max(100, 100) = 100
        for (element in results) {
            val content = element.jsonObject["content"]!!.jsonPrimitive.content
            assertEquals(100 + "... (truncated for context)".length, content.length)
        }
    }

    @Test
    fun `characterization missing content and raw_content fields leave item untouched`() {
        val input = """{"results":[{"title":"Only title","url":"https://example.com"}]}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = input,
                contextWindowTokens = 500,
                estimatedUsedTokens = 400,
                bufferTokens = 50,
            )
        assertEquals(input, result)
    }

    @Test
    fun `characterization preserves sibling top-level keys when truncated`() {
        val longContent = "A".repeat(8000)
        val resultJson = """{"query":"q","results":[{"content":"$longContent"}],"total":1}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = resultJson,
                contextWindowTokens = 1000,
                estimatedUsedTokens = 800,
                bufferTokens = 100,
                tokenCounter = OneCharOneToken,
                modelId = "test-model",
            )
        val payload = Json.parseToJsonElement(result).jsonObject
        assertEquals("q", payload["query"]!!.jsonPrimitive.content)
        assertEquals("1", payload["total"]!!.jsonPrimitive.content)
        assertTrue(payload["results"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content.endsWith("... (truncated for context)"))
    }

    @Test
    fun `characterization token counter throw falls back to degraded path`() {
        val failing =
            object : TokenCounter {
                override fun countTokens(
                    text: String,
                    modelName: String?,
                ): Int = throw IllegalStateException("boom")
            }
        val resultJson = """{"results":[{"content":"${"A".repeat(8000)}"}]}"""
        val result =
            NativeToolResultFormatter.truncateToolResult(
                resultJson = resultJson,
                contextWindowTokens = 1000,
                estimatedUsedTokens = 800,
                bufferTokens = 100,
                tokenCounter = failing,
                modelId = "test-model",
            )
        assertTrue(result.length <= 400 + "... (truncated for context)".length)
        assertTrue(result.endsWith("... (truncated for context)"))
    }
}

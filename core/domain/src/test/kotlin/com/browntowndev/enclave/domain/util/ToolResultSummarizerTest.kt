package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolResultSummarizerTest {
    @Test
    fun `web search summarizes count and query with result list detail`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "web_search",
                argumentsJson = """{"query":"best espresso"}""",
                resultJson =
                    """{"results":[{"title":"A","url":"https://example.com/a","content":"x"},""" +
                        """{"title":"B","url":"https://example.com/b","content":"y"}]}""",
            )

        assertTrue(result.summary.contains("best espresso"), result.summary)
        assertTrue(result.summary.contains("2 results"), result.summary)
        assertTrue(result.detailJson?.contains("https://example.com/a") == true, result.detailJson)
        assertTrue(result.detailJson?.contains("https://example.com/b") == true, result.detailJson)
        assertNull(result.failureMessage)
    }

    @Test
    fun `web extract summarizes host and size`() {
        val content = "x".repeat(42)
        val result =
            ToolResultSummarizer.summarize(
                toolName = "web_extract",
                argumentsJson = """{"urls":["https://example.com/page"]}""",
                resultJson = """{"url":"https://example.com/page","content":"$content"}""",
            )

        assertEquals("Read example.com (42 chars)", result.summary)
        assertTrue(result.detailJson?.contains("\"host\":\"example.com\"") == true, result.detailJson)
        assertTrue(result.detailJson?.contains("\"size\":42") == true, result.detailJson)
    }

    @Test
    fun `artifact summarizes title id and blocks`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "start_artifact",
                argumentsJson = """{"title":"Plan"}""",
                resultJson = """{"artifact_id":"art-1","title":"Plan","total_blocks":3}""",
            )

        assertTrue(result.summary.contains("Plan"), result.summary)
        assertTrue(result.summary.contains("art-1"), result.summary)
        assertTrue(result.summary.contains("3 blocks"), result.summary)
        assertTrue(result.detailJson?.contains("\"artifactId\":\"art-1\"") == true, result.detailJson)
    }

    @Test
    fun `media summarizes type count and prompt`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "generate_image",
                argumentsJson = """{"prompt":"a red kite"}""",
                resultJson = """{"asset_uris":["content://media/1"],"asset_types":["image"],"asset_prompts":["a red kite"]}""",
            )

        assertTrue(result.summary.contains("image"), result.summary)
        assertTrue(result.summary.contains("a red kite"), result.summary)
        assertTrue(result.detailJson?.contains("\"type\":\"image\"") == true, result.detailJson)
        assertTrue(result.detailJson?.contains("\"count\":1") == true, result.detailJson)
    }

    @Test
    fun `generic fallback uses display name and primary argument`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "search_chat_history",
                argumentsJson = """{"queries":["old trip"]}""",
                resultJson = """{"hits":2}""",
            )

        assertTrue(result.summary.contains("Searching chat history"), result.summary)
        assertTrue(result.summary.contains("old trip"), result.summary)
    }

    @Test
    fun `soft failure summarizes from result error`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "web_search",
                argumentsJson = """{"query":"cats"}""",
                resultJson = """{"error":"network_unavailable","message":"No internet access."}""",
                softFailure = true,
            )

        assertEquals("network_unavailable", result.failureMessage)
        assertTrue(result.summary.contains("failed"), result.summary)
    }

    @Test
    fun `summarizeSafely returns the summary for a clean result`() {
        val result =
            ToolResultSummarizer.summarizeSafely(
                toolName = "web_search",
                argumentsJson = """{"query":"cats"}""",
                resultJson = """{"results":[]}""",
            )

        assertTrue(result.summary.contains("cats"), result.summary)
        assertNull(result.failureMessage)
    }

    @Test
    fun `null error field is not a failure`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "some_tool",
                argumentsJson = """{"query":"cats"}""",
                resultJson = """{"error":null}""",
            )

        assertNull(result.failureMessage)
        assertTrue(!result.summary.contains("failed"), result.summary)
    }

    @Test
    fun `boolean error field is not a failure`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "some_tool",
                argumentsJson = """{"query":"cats"}""",
                resultJson = """{"error":false}""",
            )

        assertNull(result.failureMessage)
        assertTrue(!result.summary.contains("failed"), result.summary)
    }

    @Test
    fun `numeric error field is not a failure`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "some_tool",
                argumentsJson = """{"query":"cats"}""",
                resultJson = """{"error":42}""",
            )

        assertNull(result.failureMessage)
        assertTrue(!result.summary.contains("failed"), result.summary)
    }

    @Test
    fun `generic fallback ignores a non-string primary argument`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "some_tool",
                argumentsJson = """{"query":false}""",
                resultJson = """{}""",
            )

        assertEquals("some_tool", result.summary)
    }

    @Test
    fun `artifact ignores non-string title and id but keeps numeric block count`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "start_artifact",
                argumentsJson = """{"title":"Plan"}""",
                resultJson = """{"artifact_id":123,"title":42,"total_blocks":3}""",
            )

        assertTrue(result.summary.contains("Plan"), result.summary)
        assertTrue(result.summary.contains("3 blocks"), result.summary)
        assertTrue(!result.summary.contains("42"), result.summary)
        assertTrue(!result.summary.contains("123"), result.summary)
        assertTrue(result.detailJson?.contains("123") != true, result.detailJson)
    }

    @Test
    fun `media keeps a numeric count`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "generate_image",
                argumentsJson = """{"prompt":"a kite"}""",
                resultJson = """{"media_type":"image","count":2}""",
            )

        assertTrue(result.summary.contains("image x2"), result.summary)
    }

    @Test
    fun `web extract ignores non-string url and content`() {
        val resultJson = """{"url":42,"content":false}"""
        val result =
            ToolResultSummarizer.summarize(
                toolName = "web_extract",
                argumentsJson = """{"urls":["https://example.com/page"]}""",
                resultJson = resultJson,
            )

        assertEquals("Read example.com (${resultJson.length} chars)", result.summary)
    }

    @Test
    fun `soft failure with null error still fails with generic message`() {
        val result =
            ToolResultSummarizer.summarize(
                toolName = "some_tool",
                argumentsJson = """{"query":"cats"}""",
                resultJson = """{"error":null}""",
                softFailure = true,
            )

        assertEquals("Tool execution failed", result.failureMessage)
    }
}

@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the OpenAI Java SDK surface (third-party SDK boundary).
package com.browntowndev.enclave.core.infrastructure.inference.openai

import com.openai.models.chat.completions.ChatCompletionChunk
import com.openai.models.completions.CompletionUsage
import com.openai.models.completions.CompletionUsage.PromptTokensDetails
import com.openai.models.responses.Response
import com.openai.models.responses.ResponseUsage
import io.mockk.every
import io.mockk.mockk
import com.openai.core.JsonValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.Optional

class OpenAiStreamUsageAccumulatorTest {
    @Test
    fun accumulateOpenAiStreamUsage_appliesUsageWhenChoicesEmpty() {
        val state = OpenAiStreamUsageAccumulator()
        val event = mockk<ChatCompletionChunk>()
        val usage = mockk<CompletionUsage>()
        val promptDetails = mockk<PromptTokensDetails>()

        every { event.usage() } returns Optional.of(usage)
        every { usage.promptTokensOrThrow() } returns 12_000L
        every { usage.completionTokensOrThrow() } returns 50L
        every { usage.completionTokensDetails() } returns Optional.empty()
        every { usage.promptTokensDetails() } returns Optional.of(promptDetails)
        every { usage._allProperties() } returns emptyMap()
        every { promptDetails.cachedTokens() } returns Optional.of(9_500L)
        every { promptDetails.cacheWriteTokens() } returns Optional.empty()
        every { promptDetails._allProperties() } returns emptyMap()
        every { event.choices() } returns Optional.empty()

        accumulateOpenAiStreamUsage(event, state)

        assertEquals(12_000, state.inputTokens)
        assertEquals(50, state.outputTokens)
        assertEquals(9_500, state.cacheReadInputTokens)
    }

    @Test
    fun accumulateResponseStreamUsage_mapsInputOutputCacheAndReasoning() {
        val state = OpenAiStreamUsageAccumulator()
        val usage = mockk<ResponseUsage>()
        val inputDetails = mockk<ResponseUsage.InputTokensDetails>()
        val outputDetails = mockk<ResponseUsage.OutputTokensDetails>()

        every { usage.inputTokensOrThrow() } returns 12_000L
        every { usage.outputTokensOrThrow() } returns 50L
        every { usage.inputTokensDetailsOrThrow() } returns inputDetails
        every { usage.outputTokensDetailsOrThrow() } returns outputDetails
        every { inputDetails.cachedTokensOrThrow() } returns 9_500L
        every { inputDetails.cacheWriteTokens() } returns Optional.of(0L)
        every { inputDetails._allProperties() } returns emptyMap()
        every { outputDetails.reasoningTokensOrThrow() } returns 12L
        every { usage._allProperties() } returns emptyMap()

        accumulateResponseStreamUsage(usage, state)

        assertEquals(12_000, state.inputTokens)
        assertEquals(50, state.outputTokens)
        assertEquals(9_500, state.cacheReadInputTokens)
        assertEquals(12, state.reasoningTokens)
    }

    @Test
    fun accumulateResponseStreamUsage_readsUsageFromCompletedResponse() {
        val state = OpenAiStreamUsageAccumulator()
        val response = mockk<Response>()
        val usage = mockk<ResponseUsage>()
        val inputDetails = mockk<ResponseUsage.InputTokensDetails>()
        val outputDetails = mockk<ResponseUsage.OutputTokensDetails>()

        every { response.usage() } returns Optional.of(usage)
        every { usage.inputTokensOrThrow() } returns 1_000L
        every { usage.outputTokensOrThrow() } returns 200L
        every { usage.inputTokensDetailsOrThrow() } returns inputDetails
        every { usage.outputTokensDetailsOrThrow() } returns outputDetails
        every { inputDetails.cachedTokensOrThrow() } returns 400L
        every { inputDetails.cacheWriteTokens() } returns Optional.of(0L)
        every { inputDetails._allProperties() } returns emptyMap()
        every { outputDetails.reasoningTokensOrThrow() } returns 0L
        every { usage._allProperties() } returns emptyMap()

        accumulateResponseStreamUsage(response, state)

        assertEquals(1_000, state.inputTokens)
        assertEquals(200, state.outputTokens)
        assertEquals(400, state.cacheReadInputTokens)
        assertEquals(null, state.reasoningTokens)
    }

    @Test
    fun accumulateOpenAiStreamUsage_keepsLargerInputTokensAcrossTwoUsageChunks() {
        val state = OpenAiStreamUsageAccumulator()
        val chunk1 = mockCompletionChunk(promptTokens = 1_000L, completionTokens = 400L)
        val chunk2 = mockCompletionChunk(promptTokens = 500L, completionTokens = 0L)

        accumulateOpenAiStreamUsage(chunk1, state)
        accumulateOpenAiStreamUsage(chunk2, state)

        assertEquals(1_000, state.inputTokens)
    }

    @Test
    fun accumulateOpenAiStreamUsage_doesNotClobberOutputTokensWithTrailingZeroChunk() {
        val state = OpenAiStreamUsageAccumulator()
        val chunk1 = mockCompletionChunk(promptTokens = 1_000L, completionTokens = 400L)
        val chunk2 = mockCompletionChunk(promptTokens = 500L, completionTokens = 0L)

        accumulateOpenAiStreamUsage(chunk1, state)
        accumulateOpenAiStreamUsage(chunk2, state)

        assertEquals(400, state.outputTokens)
    }

    @Test
    fun accumulateOpenAiStreamUsage_stillAppliesFinalUsageOnEmptyChoicesChunk() {
        val state = OpenAiStreamUsageAccumulator()
        val event = mockk<ChatCompletionChunk>()
        val usage = mockk<CompletionUsage>()
        val promptDetails = mockk<PromptTokensDetails>()

        every { event.usage() } returns Optional.of(usage)
        every { usage.promptTokensOrThrow() } returns 12_000L
        every { usage.completionTokensOrThrow() } returns 50L
        every { usage.completionTokensDetails() } returns Optional.empty()
        every { usage.promptTokensDetails() } returns Optional.of(promptDetails)
        every { usage._allProperties() } returns emptyMap()
        every { promptDetails.cachedTokens() } returns Optional.of(9_500L)
        every { promptDetails.cacheWriteTokens() } returns Optional.empty()
        every { promptDetails._allProperties() } returns emptyMap()
        every { event.choices() } returns Optional.empty()

        accumulateOpenAiStreamUsage(event, state)

        assertEquals(12_000, state.inputTokens)
        assertEquals(50, state.outputTokens)
        assertEquals(9_500, state.cacheReadInputTokens)
    }

    @Test
    fun accumulateOpenAiStreamUsage_parsesOpenRouterExactCost() {
        val state = OpenAiStreamUsageAccumulator()
        val event = mockk<ChatCompletionChunk>()
        val usage = mockk<CompletionUsage>()

        every { event.usage() } returns Optional.of(usage)
        every { usage.promptTokensOrThrow() } returns 100L
        every { usage.completionTokensOrThrow() } returns 20L
        every { usage.completionTokensDetails() } returns Optional.empty()
        every { usage.promptTokensDetails() } returns Optional.empty()
        every { usage._allProperties() } returns mapOf("cost" to JsonValue.from(0.0012))
        every { event.choices() } returns Optional.empty()

        accumulateOpenAiStreamUsage(event, state)

        assertEquals(BigDecimal("0.001200"), state.costUsd)
    }

    private fun mockCompletionChunk(
        promptTokens: Long,
        completionTokens: Long,
    ): ChatCompletionChunk {
        val event = mockk<ChatCompletionChunk>()
        val usage = mockk<CompletionUsage>()
        every { event.usage() } returns Optional.of(usage)
        every { usage.promptTokensOrThrow() } returns promptTokens
        every { usage.completionTokensOrThrow() } returns completionTokens
        every { usage.completionTokensDetails() } returns Optional.empty()
        every { usage.promptTokensDetails() } returns Optional.empty()
        every { usage._allProperties() } returns emptyMap()
        every { event.choices() } returns Optional.empty()
        return event
    }

    @Test
    fun testRealJsonDeserialization() {
        val json = """
            {
              "prompt_tokens": 12000,
              "completion_tokens": 50,
              "total_tokens": 12050,
              "prompt_tokens_details": {
                "cached_tokens": 9500
              }
            }
        """.trimIndent()
        val mapper = com.fasterxml.jackson.databind.ObjectMapper()
        val usage = mapper.readValue(json, CompletionUsage::class.java)
        assertEquals(12000L, usage.promptTokensOrThrow())
        assertEquals(50L, usage.completionTokensOrThrow())
        val detailsOpt = usage.promptTokensDetails()
        org.junit.jupiter.api.Assertions.assertTrue(detailsOpt.isPresent)
        val details = detailsOpt.get()
        val cachedOpt = details.cachedTokens()
        org.junit.jupiter.api.Assertions.assertTrue(cachedOpt.isPresent)
        assertEquals(9500L, cachedOpt.get())
    }

    @Test
    fun testRealChunkDeserialization() {
        val json = """
            {
              "id": "gen-123",
              "choices": [],
              "usage": {
                "prompt_tokens": 12000,
                "completion_tokens": 50,
                "total_tokens": 12050,
                "prompt_tokens_details": {
                  "cached_tokens": 9500
                }
              }
            }
        """.trimIndent()
        val mapper = com.fasterxml.jackson.databind.ObjectMapper()
        val chunk = mapper.readValue(json, ChatCompletionChunk::class.java)
        val state = OpenAiStreamUsageAccumulator()
        accumulateOpenAiStreamUsage(chunk, state)
        assertEquals(12000, state.inputTokens)
        assertEquals(50, state.outputTokens)
        assertEquals(9500, state.cacheReadInputTokens)
    }

    @Test
    fun testRealChunkDeserializationWithCacheWriteTokens() {
        val json = """
            {
              "id": "gen-123",
              "choices": [],
              "usage": {
                "prompt_tokens": 12000,
                "completion_tokens": 50,
                "total_tokens": 12050,
                "prompt_tokens_details": {
                  "cached_tokens": 9500,
                  "cache_write_tokens": 1000
                }
              }
            }
        """.trimIndent()
        val mapper = com.fasterxml.jackson.databind.ObjectMapper()
        val chunk = mapper.readValue(json, ChatCompletionChunk::class.java)
        val state = OpenAiStreamUsageAccumulator()
        accumulateOpenAiStreamUsage(chunk, state)
        assertEquals(12000, state.inputTokens)
        assertEquals(50, state.outputTokens)
        assertEquals(9500, state.cacheReadInputTokens)
        assertEquals(1000, state.cacheWriteInputTokens)
    }

    @Test
    fun accumulateResponseStreamUsage_mapsCacheWriteTokens() {
        val state = OpenAiStreamUsageAccumulator()
        val usage = mockk<ResponseUsage>()
        val inputDetails = mockk<ResponseUsage.InputTokensDetails>()
        val outputDetails = mockk<ResponseUsage.OutputTokensDetails>()

        every { usage.inputTokensOrThrow() } returns 12_000L
        every { usage.outputTokensOrThrow() } returns 50L
        every { usage.inputTokensDetailsOrThrow() } returns inputDetails
        every { usage.outputTokensDetailsOrThrow() } returns outputDetails
        every { inputDetails.cachedTokensOrThrow() } returns 9_500L
        every { inputDetails.cacheWriteTokens() } returns Optional.of(0L)
        every { outputDetails.reasoningTokensOrThrow() } returns 0L
        every { usage._allProperties() } returns emptyMap()
        
        val cacheWriteVal = JsonValue.from(1000)
        every { inputDetails._allProperties() } returns mapOf("cache_write_tokens" to cacheWriteVal)

        accumulateResponseStreamUsage(usage, state)

        assertEquals(12_000, state.inputTokens)
        assertEquals(50, state.outputTokens)
        assertEquals(9_500, state.cacheReadInputTokens)
        assertEquals(1000, state.cacheWriteInputTokens)
    }

    @Test
    fun accumulateOpenAiStreamUsage_accumulatesCacheWriteTokensFromDetailsAdditionalProperties() {
        val state = OpenAiStreamUsageAccumulator()
        val event = mockk<ChatCompletionChunk>()
        val usage = mockk<CompletionUsage>()
        val promptDetails = mockk<PromptTokensDetails>()

        every { event.usage() } returns Optional.of(usage)
        every { usage.promptTokensOrThrow() } returns 12_000L
        every { usage.completionTokensOrThrow() } returns 50L
        every { usage.completionTokensDetails() } returns Optional.empty()
        every { usage.promptTokensDetails() } returns Optional.of(promptDetails)
        every { usage._allProperties() } returns emptyMap()
        every { promptDetails.cachedTokens() } returns Optional.of(9_500L)
        every { promptDetails.cacheWriteTokens() } returns Optional.empty()
        
        val cacheWriteVal = JsonValue.from(1000)
        every { promptDetails._allProperties() } returns mapOf("cache_write_tokens" to cacheWriteVal)
        every { event.choices() } returns Optional.empty()

        accumulateOpenAiStreamUsage(event, state)

        assertEquals(12_000, state.inputTokens)
        assertEquals(50, state.outputTokens)
        assertEquals(9_500, state.cacheReadInputTokens)
        assertEquals(1000, state.cacheWriteInputTokens)
    }

    @Test
    fun testRealChunkDeserializationWithOpenRouterFlatCachingKeys() {
        val json = """
            {
              "id": "gen-123",
              "choices": [],
              "usage": {
                "prompt_tokens": 12000,
                "completion_tokens": 50,
                "total_tokens": 12050,
                "cache_read_tokens": 9500,
                "cache_write_tokens": 1000
              }
            }
        """.trimIndent()
        val mapper = com.fasterxml.jackson.databind.ObjectMapper()
        val chunk = mapper.readValue(json, ChatCompletionChunk::class.java)
        val state = OpenAiStreamUsageAccumulator()
        accumulateOpenAiStreamUsage(chunk, state)
        assertEquals(12000, state.inputTokens)
        assertEquals(50, state.outputTokens)
        assertEquals(9500, state.cacheReadInputTokens)
        assertEquals(1000, state.cacheWriteInputTokens)
    }

    @Test
    fun accumulateResponseStreamUsage_mapsOpenRouterFlatCachingKeys() {
        val state = OpenAiStreamUsageAccumulator()
        val usage = mockk<ResponseUsage>()
        val inputDetails = mockk<ResponseUsage.InputTokensDetails>()
        val outputDetails = mockk<ResponseUsage.OutputTokensDetails>()

        every { usage.inputTokensOrThrow() } returns 12_000L
        every { usage.outputTokensOrThrow() } returns 50L
        every { usage.inputTokensDetailsOrThrow() } returns inputDetails
        every { usage.outputTokensDetailsOrThrow() } returns outputDetails
        every { inputDetails.cachedTokensOrThrow() } returns 0L
        every { inputDetails.cacheWriteTokens() } returns Optional.of(0L)
        every { inputDetails._allProperties() } returns emptyMap()
        every { outputDetails.reasoningTokensOrThrow() } returns 0L
        
        every { usage._allProperties() } returns mapOf(
            "cache_read_tokens" to JsonValue.from(9500),
            "cache_write_tokens" to JsonValue.from(1000)
        )

        accumulateResponseStreamUsage(usage, state)

        assertEquals(12_000, state.inputTokens)
        assertEquals(50, state.outputTokens)
        assertEquals(9500, state.cacheReadInputTokens)
        assertEquals(1000, state.cacheWriteInputTokens)
    }
}


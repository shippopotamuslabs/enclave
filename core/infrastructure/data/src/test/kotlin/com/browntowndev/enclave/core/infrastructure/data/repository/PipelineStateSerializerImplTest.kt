package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.domain.model.inference.PipelineState
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PipelineStateSerializerImplTest {
    private val serializer = PipelineStateSerializerImpl()

    @Test
    fun `toJson and fromJson round-trip serialization`() {
        val original =
            PipelineState(
                chatId = "chat123",
                currentStep = PipelineStep.DRAFT_TWO,
                userMessage = "Test prompt",
                stepOutputs =
                    mapOf(
                        PipelineStep.DRAFT_ONE to "Draft one output",
                        PipelineStep.DRAFT_TWO to "Draft two output",
                    ),
                thinkingSteps = listOf("Step 1", "Step 2"),
                startTimeMs = 1000L,
            )

        val restored = serializer.fromJson(serializer.toJson(original))

        assertEquals(original, restored)
    }

    @Test
    fun `toJson omits fields at their defaults like the former domain serializer`() {
        val state = PipelineState("chat-1", PipelineStep.SYNTHESIS, "private prompt", startTimeMs = 1L)

        assertEquals(
            """{"chatId":"chat-1","currentStep":"SYNTHESIS","userMessage":"private prompt","startTimeMs":1}""",
            serializer.toJson(state),
        )
    }

    @Test
    fun `toJson serializes step outputs with enum names as map keys`() {
        val state =
            PipelineState(
                chatId = "chat123",
                currentStep = PipelineStep.DRAFT_TWO,
                userMessage = "Test prompt",
                stepOutputs =
                    mapOf(
                        PipelineStep.DRAFT_ONE to "Draft one output",
                        PipelineStep.DRAFT_TWO to "Draft two output",
                    ),
                thinkingSteps = listOf("Step 1", "Step 2"),
                startTimeMs = 1000L,
                toolingEnabled = true,
            )

        assertEquals(
            """{"chatId":"chat123","currentStep":"DRAFT_TWO","userMessage":"Test prompt","stepOutputs":{"DRAFT_ONE":"Draft one output","DRAFT_TWO":"Draft two output"},"thinkingSteps":["Step 1","Step 2"],"startTimeMs":1000,"toolingEnabled":true}""",
            serializer.toJson(state),
        )
    }

    @Test
    fun `fromJson decodes a legacy payload written by the domain serializer`() {
        val legacyJson =
            """{"chatId":"chat123","currentStep":"DRAFT_TWO","userMessage":"Test prompt","stepOutputs":{"DRAFT_ONE":"Draft one output","DRAFT_TWO":"Draft two output"},"thinkingSteps":["Step 1","Step 2"],"startTimeMs":1000}"""

        assertEquals(
            PipelineState(
                chatId = "chat123",
                currentStep = PipelineStep.DRAFT_TWO,
                userMessage = "Test prompt",
                stepOutputs =
                    mapOf(
                        PipelineStep.DRAFT_ONE to "Draft one output",
                        PipelineStep.DRAFT_TWO to "Draft two output",
                    ),
                thinkingSteps = listOf("Step 1", "Step 2"),
                startTimeMs = 1000L,
            ),
            serializer.fromJson(legacyJson),
        )
    }

    @Test
    fun `fromJson decodes a legacy payload that omits defaulted fields`() {
        val before = System.currentTimeMillis()

        val restored =
            serializer.fromJson(
                """{"chatId":"chat-1","currentStep":"DRAFT_ONE","userMessage":"Hello"}""",
            )

        val after = System.currentTimeMillis()
        assertEquals("chat-1", restored.chatId)
        assertEquals(PipelineStep.DRAFT_ONE, restored.currentStep)
        assertEquals("Hello", restored.userMessage)
        assertEquals(emptyMap<PipelineStep, String>(), restored.stepOutputs)
        assertEquals(emptyList<String>(), restored.thinkingSteps)
        assertTrue(restored.toolingEnabled.not())
        assertTrue(restored.startTimeMs in before..after)
    }

    @Test
    fun `round-trip preserves non-default toolingEnabled`() {
        val original =
            PipelineState(
                chatId = "chat-1",
                currentStep = PipelineStep.FINAL,
                userMessage = "Hello",
                startTimeMs = 42L,
                toolingEnabled = true,
            )

        assertEquals(original, serializer.fromJson(serializer.toJson(original)))
    }
}

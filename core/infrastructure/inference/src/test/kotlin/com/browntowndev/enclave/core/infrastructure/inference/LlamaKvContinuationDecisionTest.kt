package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LlamaKvContinuationDecisionTest {
    @Test
    fun `valid continuation has no failure reason`() {
        val decision = decide()
        assertTrue(decision.valid)
        assertNull(decision.failureWhy)
        assertTrue(
            isKvContinuationValid(
                inputs = inputs(),
                stored = stored(),
                prefixMismatchIndex = -1,
                continuationValid = true,
            ),
        )
    }

    @Test
    fun `decision prioritizes cleared kv flag over every other mismatch`() {
        val decision =
            decide(
                continuationValid = false,
                storedRevision = 8L,
                storedSystemPrompt = "other",
                storedTranscriptSize = 99,
                prefixMismatchIndex = 0,
            )
        assertFalse(decision.valid)
        assertEquals("kv continuation flag is false", decision.failureWhy)
    }

    @Test
    fun `decision reports revision before prompt size and prefix`() {
        val decision =
            decide(
                storedRevision = 8L,
                storedSystemPrompt = "other",
                storedTranscriptSize = 99,
                prefixMismatchIndex = 0,
            )
        assertEquals("transcript revision changed", decision.failureWhy)
    }

    @Test
    fun `decision reports system prompt before size and prefix`() {
        val decision =
            decide(
                storedSystemPrompt = "other",
                storedTranscriptSize = 99,
                prefixMismatchIndex = 0,
            )
        assertEquals("system prompt changed", decision.failureWhy)
    }

    @Test
    fun `decision reports did-not-grow before prefix mismatch`() {
        val decision =
            decide(
                storedTranscriptSize = 2,
                prefixMismatchIndex = 0,
            )
        assertEquals("follow-up transcript did not grow", decision.failureWhy)
    }

    @Test
    fun `decision reports prefix mismatch index without message content`() {
        val decision =
            decide(
                sessionMessages =
                    listOf(
                        message("a", "shared"),
                        message("b", "secret steer text"),
                    ),
                storedTranscriptSize = 1,
                prefixMismatchIndex = 1,
            )
        assertFalse(decision.valid)
        assertEquals("prefix mismatch at 1", decision.failureWhy)
        assertFalse(decision.failureWhy.orEmpty().contains("secret steer text"))
    }

    @Test
    fun `stopped without prefix wins before cleared kv flag`() {
        val why =
            llamaSteerPrefillWhy(
                facts =
                    facts(
                        stoppedWithoutPrefix = true,
                        continuationValid = false,
                        storedRevision = 8L,
                    ),
                sessionMessages = listOf(message("a", "secret steer text")),
                storedTranscript = listOf(message("a", "secret transcript text")),
            )
        assertEquals("stopped generation reused no kv prefix", why)
    }

    @Test
    fun `steer why shares decision arms and never contains steer or transcript content`() {
        val why =
            llamaSteerPrefillWhy(
                facts = facts(),
                sessionMessages =
                    listOf(
                        message("a", "shared"),
                        message("b", "secret steer text"),
                        message("c", "tail"),
                    ),
                storedTranscript =
                    listOf(
                        message("a", "shared"),
                        message("b", "secret transcript text"),
                    ),
            )
        assertEquals("prefix mismatch at 1", why)
        assertFalse(why.contains("secret steer text"))
        assertFalse(why.contains("secret transcript text"))
    }

    @Test
    fun `steer why falls back when shared decision passes`() {
        val why =
            llamaSteerPrefillWhy(
                facts = facts(),
                sessionMessages =
                    listOf(
                        message("a", "shared"),
                        message("b", "tail"),
                    ),
                storedTranscript = listOf(message("a", "shared")),
            )
        assertEquals("kv continuation check failed", why)
    }

    private fun decide(
        continuationValid: Boolean = true,
        revision: Long? = 7L,
        storedRevision: Long? = 7L,
        systemPrompt: String = "sys",
        storedSystemPrompt: String? = "sys",
        sessionMessages: List<AgentLoopMessage> =
            listOf(
                message("a", "shared"),
                message("b", "tail"),
            ),
        storedTranscriptSize: Int = 1,
        prefixMismatchIndex: Int = -1,
    ): KvContinuationDecision =
        decideKvContinuation(
            inputs =
                KvContinuationInputs(
                    revision = revision,
                    systemPrompt = systemPrompt,
                    sessionMessages = sessionMessages,
                ),
            stored =
                StoredKvContinuation(
                    revision = storedRevision,
                    systemPrompt = storedSystemPrompt,
                    transcriptSize = storedTranscriptSize,
                ),
            prefixMismatchIndex = prefixMismatchIndex,
            continuationValid = continuationValid,
        )

    private fun inputs(): KvContinuationInputs =
        KvContinuationInputs(
            revision = 7L,
            systemPrompt = "sys",
            sessionMessages =
                listOf(
                    message("a", "shared"),
                    message("b", "tail"),
                ),
        )

    private fun stored(): StoredKvContinuation =
        StoredKvContinuation(
            revision = 7L,
            systemPrompt = "sys",
            transcriptSize = 1,
        )

    private fun facts(
        stoppedWithoutPrefix: Boolean = false,
        continuationValid: Boolean = true,
        revision: Long? = 7L,
        storedRevision: Long? = 7L,
        systemPrompt: String = "sys",
        storedSystemPrompt: String? = "sys",
    ): LlamaSteerPrefillFacts =
        LlamaSteerPrefillFacts(
            stoppedWithoutPrefix = stoppedWithoutPrefix,
            continuationValid = continuationValid,
            revision = revision,
            storedRevision = storedRevision,
            systemPrompt = systemPrompt,
            storedSystemPrompt = storedSystemPrompt,
        )

    private fun message(
        id: String,
        content: String,
    ): AgentLoopMessage =
        AgentLoopMessage(
            id = id,
            role = Role.USER,
            content = content,
        )
}

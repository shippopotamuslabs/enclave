package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.core.logging.LoggingPort
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class AgentEventMapperTest {
    @Test
    fun toDomain_compactionApplied_mapsTextTruncateTier() {
        val event =
            FfiAgentEvent.CompactionApplied(
                FfiCompactionEvent(
                    tier = FfiCompactionTier.TEXT_TRUNCATE,
                    tokensBefore = 4200u,
                    tokensAfter = 2800u,
                    trigger = FfiCompactionTrigger.PREFLIGHT,
                ),
            )

        val mapped = assertIs<AgentLoopEvent.CompactionApplied>(AgentEventMapper.toDomain(event))

        assertEquals("TEXT_TRUNCATE", mapped.tier)
        assertEquals(4200, mapped.tokensBefore)
        assertEquals(2800, mapped.tokensAfter)
        assertEquals("PREFLIGHT", mapped.trigger)
    }

    @Test
    fun toDomain_compactionApplied_mapsMetadataOnly() {
        val event =
            FfiAgentEvent.CompactionApplied(
                FfiCompactionEvent(
                    tier = FfiCompactionTier.ARTIFACT_SQUASH,
                    tokensBefore = 100u,
                    tokensAfter = 40u,
                    trigger = FfiCompactionTrigger.MID_TURN,
                ),
            )

        val mapped = assertIs<AgentLoopEvent.CompactionApplied>(AgentEventMapper.toDomain(event))

        assertEquals("ARTIFACT_SQUASH", mapped.tier)
        assertEquals(100, mapped.tokensBefore)
        assertEquals(40, mapped.tokensAfter)
        assertEquals("MID_TURN", mapped.trigger)
    }

    @Test
    fun toDomain_lifecycleEvents_mapToDomainEvents() {
        val pre =
            assertIs<AgentLoopEvent.PreCompact>(
                AgentEventMapper.toDomain(FfiAgentEvent.PreCompact(FfiCompactionTrigger.PREFLIGHT)),
            )
        val post =
            assertIs<AgentLoopEvent.PostCompact>(
                AgentEventMapper.toDomain(
                    FfiAgentEvent.PostCompact(
                        trigger = FfiCompactionTrigger.PREFLIGHT,
                        summaryRef = null,
                        historyRef = "history-u0-a0",
                        transcriptRevisionAfter = 2u,
                    ),
                ),
            )

        assertEquals("PREFLIGHT", pre.trigger)
        assertEquals("history-u0-a0", post.historyRef)
        assertEquals(2L, post.transcriptRevisionAfter)
    }

    @Test
    fun `FB-K-001 maps terminal turn completed flag`() {
        val mapped =
            assertIs<AgentLoopEvent.TurnCompleted>(
                AgentEventMapper.toDomain(
                    FfiAgentEvent.TurnCompleted(turnIndex = 7u, toolCallCount = 0u, terminal = true),
                ),
            )

        assertEquals(7, mapped.index)
        assertEquals(0, mapped.toolCallCount)
        assertEquals(true, mapped.terminal)
    }

    @Test
    fun `FB-K-002 maps non-terminal turn completed flag`() {
        val mapped =
            assertIs<AgentLoopEvent.TurnCompleted>(
                AgentEventMapper.toDomain(
                    FfiAgentEvent.TurnCompleted(turnIndex = 3u, toolCallCount = 2u, terminal = false),
                ),
            )

        assertEquals(3, mapped.index)
        assertEquals(2, mapped.toolCallCount)
        assertEquals(false, mapped.terminal)
    }

    @Test
    fun toDomain_visibleAssistantText_mapsToTextToken() {
        val mapped =
            assertIs<AgentLoopEvent.TextToken>(
                AgentEventMapper.toDomain(
                    FfiAgentEvent.VisibleAssistantText(
                        text = "Sorry, something went wrong on my end. Please try again.",
                    ),
                ),
            )

        assertEquals("Sorry, something went wrong on my end. Please try again.", mapped.text)
    }

    @Test
    fun toDomain_modelApiRetryScheduled_mapsAttemptAndDelay() {
        val mapped =
            assertIs<AgentLoopEvent.ModelApiRetryScheduled>(
                AgentEventMapper.toDomain(
                    FfiAgentEvent.ModelApiRetryScheduled(
                        attempt = 2u,
                        maxAttempts = 3u,
                        delayMs = 2000uL,
                        reason = "Upstream idle timeout exceeded",
                    ),
                ),
            )

        assertEquals(2, mapped.attempt)
        assertEquals(3, mapped.maxAttempts)
        assertEquals(2000L, mapped.delayMs)
        assertEquals("Upstream idle timeout exceeded", mapped.reason)
    }

    @Test
    fun log_toolRepaired_omitsArguments() {
        val logger = RecordingLogger()

        AgentEventMapper.log(
            FfiAgentEvent.ToolRepaired(
                originalName = "web_serch",
                resolvedName = "web_search",
                confidence = 0.9f,
            ),
            logger,
        )

        val message = logger.messages.single()
        assertFalse(message.contains("arguments", ignoreCase = true))
        assertFalse(message.contains("{"))
    }

    private class RecordingLogger : LoggingPort {
        val messages = mutableListOf<String>()

        override fun debug(
            tag: String,
            message: String,
        ) {
            messages += message
        }

        override fun info(
            tag: String,
            message: String,
        ) {
            messages += message
        }

        override fun warning(
            tag: String,
            message: String,
        ) {
            messages += message
        }

        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            messages += message
        }
        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
            correlationId: String?,
        ) {
            error(tag, message, throwable)
        }
    }
}

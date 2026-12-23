package com.browntowndev.enclave.core.infrastructure.data.profile.parse

import com.browntowndev.enclave.domain.model.profile.ConversationProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Characterization tests for the shared export-parser core (ENC-942): the three
 * parsers share one top-level parse loop and health-report accounting. These
 * pin the loop-level contract (bad JSON, non-array roots, malformed entries,
 * empty-message policy) that the dedupe must preserve exactly.
 */
class BaseExportParserCharacterizationTest {
    private val anthropic = AnthropicExportParser()
    private val openAi = OpenAiExportParser()
    private val generic = GenericFallbackParser()

    @Test
    fun `invalid JSON yields empty records and zeroed report for every parser`() {
        val parsers =
            listOf(
                anthropic to ConversationProvider.ANTHROPIC,
                openAi to ConversationProvider.OPENAI,
                generic to ConversationProvider.UNKNOWN,
            )
        for ((parser, provider) in parsers) {
            val (records, report) = parser.parse("conversations.json", "not json at all {{{")
            assertTrue(records.isEmpty(), "records for $provider")
            assertEquals(provider, report.provider)
            assertEquals(0, report.totalEntries)
            assertEquals(0, report.extractedConversations)
            assertEquals(0, report.totalMessages)
            assertEquals(0, report.messagesWithText)
            assertEquals(0, report.skippedMalformed)
        }
    }

    @Test
    fun `non-array root yields empty records and zeroed report for every parser`() {
        val parsers =
            listOf(
                anthropic to ConversationProvider.ANTHROPIC,
                openAi to ConversationProvider.OPENAI,
                generic to ConversationProvider.UNKNOWN,
            )
        for ((parser, provider) in parsers) {
            val (records, report) = parser.parse("conversations.json", """{"id":"x"}""")
            assertTrue(records.isEmpty(), "records for $provider")
            assertEquals(provider, report.provider)
            assertEquals(0, report.totalEntries)
            assertEquals(0, report.skippedMalformed)
        }
    }

    @Test
    fun `non-object elements and id-less objects count as skipped`() {
        val (anthropicRecords, anthropicReport) = anthropic.parse("conversations.json", """[1, "x", {}]""")
        assertTrue(anthropicRecords.isEmpty())
        assertEquals(3, anthropicReport.totalEntries)
        assertEquals(3, anthropicReport.skippedMalformed)
        assertEquals(0, anthropicReport.extractedConversations)

        val (openAiRecords, openAiReport) = openAi.parse("conversations.json", """[1, {}]""")
        assertTrue(openAiRecords.isEmpty())
        assertEquals(2, openAiReport.totalEntries)
        assertEquals(2, openAiReport.skippedMalformed)

        val (genericRecords, genericReport) = generic.parse("export.json", """[1, {"id":"a"}]""")
        assertTrue(genericRecords.isEmpty())
        assertEquals(2, genericReport.totalEntries)
        assertEquals(2, genericReport.skippedMalformed)
    }

    @Test
    fun `provider parsers keep empty-message conversations but generic fallback skips them`() {
        val anthropicJson = """[{"uuid":"u1","chat_messages":[]}]"""
        val (anthropicRecords, anthropicReport) = anthropic.parse("conversations.json", anthropicJson)
        assertEquals(1, anthropicRecords.size)
        assertEquals(0, anthropicRecords[0].messages.size)
        assertEquals(1, anthropicReport.extractedConversations)
        assertEquals(0, anthropicReport.skippedMalformed)

        val openAiJson = """[{"id":"o1","mapping":{"n1":{"parent":null,"message":{"author":{"role":"user"},"content":{"content_type":"text","parts":["hi"]}}}},"current_node":"n1"}]"""
        val (openAiRecords, _) = openAi.parse("conversations.json", openAiJson)
        assertEquals(1, openAiRecords.size)
        assertEquals(1, openAiRecords[0].messages.size)

        val genericJson = """[{"id":"g1","messages":[]}]"""
        val (genericRecords, genericReport) = generic.parse("export.json", genericJson)
        assertTrue(genericRecords.isEmpty())
        assertEquals(1, genericReport.totalEntries)
        assertEquals(1, genericReport.skippedMalformed)
        assertEquals(0, genericReport.extractedConversations)
    }
}

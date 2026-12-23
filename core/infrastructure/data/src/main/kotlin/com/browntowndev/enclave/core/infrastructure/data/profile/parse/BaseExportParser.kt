package com.browntowndev.enclave.core.infrastructure.data.profile.parse

import com.browntowndev.enclave.application.port.profile.ConversationExportParserPort
import com.browntowndev.enclave.domain.model.profile.ConversationProvider
import com.browntowndev.enclave.domain.model.profile.ConversationRecord
import com.browntowndev.enclave.domain.model.profile.ParseHealthReport
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Shared top-level parse loop for the JSON-array export parsers (ENC-942).
 *
 * Subclasses supply only format-specific extraction via [parseConversation];
 * JSON decoding, malformed-entry accounting, and health-report assembly live
 * here exactly once. Behavior (including the generic fallback's
 * [requireNonEmptyMessages] policy) is unchanged from the former per-parser
 * copies.
 */
abstract class BaseExportParser(
    override val provider: ConversationProvider,
) : ConversationExportParserPort {
    /**
     * Whether a successfully parsed conversation with zero messages counts as
     * extracted (provider parsers) or skipped (generic fallback).
     */
    protected open val requireNonEmptyMessages: Boolean = false

    override fun parse(
        entryName: String,
        content: String,
    ): Pair<List<ConversationRecord>, ParseHealthReport> {
        val topLevel =
            runCatching { parserJson.parseToJsonElement(content) }.getOrNull()
                ?: return emptyList<ConversationRecord>() to emptyReport(0)

        val array =
            topLevel as? JsonArray
                ?: return emptyList<ConversationRecord>() to emptyReport(0)

        val totalEntries = array.size
        val records = mutableListOf<ConversationRecord>()
        var totalMessages = 0
        var messagesWithText = 0
        var skipped = 0

        for ((index, element) in array.withIndex()) {
            val obj =
                element as? JsonObject ?: run {
                    skipped++
                    continue
                }
            runCatching {
                val record = parseConversation(obj, index)
                if (record != null && (!requireNonEmptyMessages || record.messages.isNotEmpty())) {
                    records.add(record)
                    totalMessages += record.messages.size
                    messagesWithText += record.messages.count { it.content.isNotBlank() }
                } else {
                    skipped++
                }
            }.onFailure { skipped++ }
        }

        return records to
            ParseHealthReport(
                provider = provider,
                totalEntries = totalEntries,
                extractedConversations = records.size,
                totalMessages = totalMessages,
                messagesWithText = messagesWithText,
                skippedMalformed = skipped,
            )
    }

    /** Extracts one conversation from its top-level object, or null when malformed. */
    protected abstract fun parseConversation(
        obj: JsonObject,
        index: Int,
    ): ConversationRecord?

    protected fun emptyReport(total: Int) =
        ParseHealthReport(
            provider = provider,
            totalEntries = total,
            extractedConversations = 0,
            totalMessages = 0,
            messagesWithText = 0,
            skippedMalformed = total,
        )
}

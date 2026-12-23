package com.browntowndev.enclave.core.infrastructure.data.profile.parse

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.profile.ConversationMessage
import com.browntowndev.enclave.domain.model.profile.ConversationProvider
import com.browntowndev.enclave.domain.model.profile.ConversationRecord
import com.browntowndev.enclave.domain.model.profile.MessageRole
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Last-resort parser for JSON exports with no matching provider parser.
 *
 * Strategy: walk the top-level structure looking for arrays of objects that appear to be
 * conversation turns (have role-like and text-like fields). Degrades gracefully — produces
 * partial signal rather than zero.
 */
class GenericFallbackParser
    @javax.inject.Inject
    constructor() : BaseExportParser(ConversationProvider.UNKNOWN) {
        // Generic extraction is speculative, so a record with no usable
        // messages counts as skipped rather than extracted (the provider
        // parsers keep such records — see BaseExportParser).
        override val requireNonEmptyMessages: Boolean = true

        override fun canHandle(
            entryName: String,
            contentPreview: String,
        ): Boolean = entryName.endsWith(".json") && contentPreview.trimStart().startsWith("[")

        override fun parseConversation(
            obj: JsonObject,
            index: Int,
        ): ConversationRecord? {
            val id = KNOWN_ID_KEYS.firstNotNullOfOrNull { obj.stringOrNull(it) } ?: index.toString()
            val title = KNOWN_TITLE_KEYS.firstNotNullOfOrNull { obj.stringOrNull(it) } ?: "Untitled"
            val createdAt = KNOWN_DATE_KEYS.firstNotNullOfOrNull { obj.stringOrNull(it) }?.parseIso8601Ms()

            // Try to find a messages array in any known key
            val messagesArray =
                KNOWN_MESSAGES_KEYS
                    .firstNotNullOfOrNull { key -> obj[key]?.let { it as? JsonArray } }
                    ?: return null

            val messages =
                messagesArray.mapIndexedNotNull { messageIndex, msgEl ->
                    (msgEl as? JsonObject)?.let { tryExtractMessage(it, messageIndex) }
                }

            return ConversationRecord(
                externalId = id,
                title = title,
                provider = provider,
                createdAtMs = createdAt,
                messages = messages,
            )
        }

        private fun tryExtractMessage(
            obj: JsonObject,
            orderIndex: Int,
        ): ConversationMessage? {
            val role = KNOWN_ROLE_KEYS.firstNotNullOfOrNull { obj.stringOrNull(it) } ?: return null
            val text = KNOWN_TEXT_KEYS.firstNotNullOfOrNull { obj.stringOrNull(it) } ?: return null
            if (text.isBlank()) return null

            return ConversationMessage(
                role = role.toGenericRole(),
                content = text,
                createdAtMs = KNOWN_DATE_KEYS.firstNotNullOfOrNull { obj.stringOrNull(it) }?.parseIso8601Ms(),
                orderIndex = orderIndex,
            )
        }

        companion object {
            private val KNOWN_ID_KEYS = listOf("id", "uuid", "conversation_id")
            private val KNOWN_TITLE_KEYS = listOf("title", "name", "subject", "topic")
            private val KNOWN_DATE_KEYS = listOf("created_at", "create_time", "timestamp", "date")
            private val KNOWN_MESSAGES_KEYS = listOf("messages", "chat_messages", "turns", "history", "conversation")
            private val KNOWN_ROLE_KEYS = listOf("role", "sender", "author", "from", "type")
            private val KNOWN_TEXT_KEYS = listOf("text", "content", "message", "body", "value")
        }
    }

private fun String.toGenericRole() =
    when (lowercase()) {
        "user", "human", "person" -> MessageRole.USER
        "assistant", "ai", "bot", "model", "system" -> MessageRole.ASSISTANT
        else -> MessageRole.UNKNOWN
    }

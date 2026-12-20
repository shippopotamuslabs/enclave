package com.browntowndev.enclave.core.infrastructure.data.profile.parse

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-791 slice 4 spec tests: the profile-parser copies of
 * `JsonObject.stringOrNull` use a safe cast, so a non-primitive value reads
 * as null (and the caller falls back) instead of throwing.
 */
class StringOrNullParserTest {
    @Test
    fun `anthropic parser falls back to Untitled when name is a nested object`() {
        val json =
            """
            [
              {
                "uuid": "anth-char-1",
                "name": {"nested": "not a string"},
                "chat_messages": [
                  {"uuid": "m1", "sender": "human", "text": "hello"}
                ]
              }
            ]
            """.trimIndent()

        val (records, _) = AnthropicExportParser().parse("conversations.json", json)

        assertEquals(1, records.size)
        assertEquals("Untitled", records[0].title)
    }

    @Test
    fun `anthropic parser falls back to Untitled when name is a nested array`() {
        val json =
            """
            [
              {
                "uuid": "anth-char-2",
                "name": ["not", "a", "string"],
                "chat_messages": [
                  {"uuid": "m1", "sender": "human", "text": "hello"}
                ]
              }
            ]
            """.trimIndent()

        val (records, _) = AnthropicExportParser().parse("conversations.json", json)

        assertEquals(1, records.size)
        assertEquals("Untitled", records[0].title)
    }
}

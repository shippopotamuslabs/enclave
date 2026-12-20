package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.domain.util.escapeJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization tests (ENC-791) pinning the JSON string escaping behavior
 * that the escapeJson copies in ConversationErrorMapper and
 * LocalToolResultPolicy already get right (quotes and backslashes), written
 * before those copies were consolidated onto
 * `com.browntowndev.enclave.domain.util.escapeJson`.
 */
@Tag("characterization")
class EscapeJsonCharacterizationTest {
    @Test
    fun `quotes and backslashes are escaped`() {
        assertEquals("line\\\"break\\\\", escapeJson("line\"break\\"))
    }

    @Test
    fun `plain text is unchanged`() {
        assertEquals("web_search", escapeJson("web_search"))
        assertEquals("", escapeJson(""))
    }

    @Test
    fun `execution failed json escapes quotes in message`() {
        val json =
            ConversationErrorMapper.executionFailed(
                toolName = "web_search",
                throwable = IllegalStateException("say \"hi\""),
            )

        assertTrue(json.contains("""say \"hi\""""))
    }
}

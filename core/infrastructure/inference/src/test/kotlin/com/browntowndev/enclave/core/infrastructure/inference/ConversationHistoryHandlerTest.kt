package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurn
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationHistoryHandler
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.Role as LiteRtRole
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConversationHistoryHandlerTest {
    @Test
    fun `user row with image uris yields image bytes first and text last`() = runTest {
        val calls = mutableListOf<String>()
        val row = ChatMessage(
            role = Role.USER, content = "Hello",
            metadataJson = ConversationHistoryHandler.imageUrisMetadataJson(listOf(URI_A)),
        )
        val message = initialMessage(row, calls)
        val contents = message.contents.contents
        assertEquals(2, contents.size)
        assertTrue(contents[0] is Content.ImageBytes)
        assertEquals("Hello", (contents[1] as Content.Text).text)
        assertEquals(listOf(URI_A), calls)
    }

    @Test
    fun `blank text yields image only contents`() = runTest {
        val row = ChatMessage(
            role = Role.USER, content = "   ",
            metadataJson = ConversationHistoryHandler.imageUrisMetadataJson(listOf(URI_A)),
        )
        val contents = initialMessage(row, mutableListOf()).contents.contents
        assertEquals(1, contents.size)
        assertTrue(contents[0] is Content.ImageBytes)
    }

    @Test
    fun `multiple image uris use only the first`() = runTest {
        val calls = mutableListOf<String>()
        val row = ChatMessage(
            role = Role.USER, content = "Hello",
            metadataJson = ConversationHistoryHandler.imageUrisMetadataJson(listOf(URI_A, URI_B)),
        )
        initialMessage(row, calls)
        assertEquals(listOf(URI_A), calls)
    }

    @Test
    fun `non json metadata yields a plain text only user message`() = runTest {
        val row = ChatMessage(role = Role.USER, content = "Hello", metadataJson = "not json")
        assertTextOnly(initialMessage(row, mutableListOf()))
    }

    @Test
    fun `object elements in image uris yield a plain text only user message`() = runTest {
        val row = ChatMessage(
            role = Role.USER, content = "Hello",
            metadataJson = """{"${ConversationHistoryHandler.IMAGE_URIS_METADATA_KEY}":[{"x":1}]}""",
        )
        assertTextOnly(initialMessage(row, mutableListOf()))
    }

    @Test
    fun `numeric and null elements in image uris yield a plain text only user message`() = runTest {
        val row = ChatMessage(
            role = Role.USER, content = "Hello",
            metadataJson = """{"${ConversationHistoryHandler.IMAGE_URIS_METADATA_KEY}":[1,null,true,""]}""",
        )
        assertTextOnly(initialMessage(row, mutableListOf()))
    }

    @Test
    fun `valid element survives malformed siblings`() = runTest {
        val calls = mutableListOf<String>()
        val row = ChatMessage(
            role = Role.USER, content = "Hello",
            metadataJson = """{"${ConversationHistoryHandler.IMAGE_URIS_METADATA_KEY}":[123,"$URI_A",null]}""",
        )
        val contents = initialMessage(row, calls).contents.contents
        assertEquals(2, contents.size)
        assertTrue(contents[0] is Content.ImageBytes)
        assertEquals(listOf(URI_A), calls)
    }

    @Test
    fun `text only row is unchanged`() = runTest {
        val row = ChatMessage(role = Role.USER, content = "Hello")
        assertTextOnly(initialMessage(row, mutableListOf()))
    }

    @Test
    fun `assistant row with native tool turns expands to model tool calls and tool results`() = runTest {
        val turns = listOf(
            CompletedNativeToolTurn("tavily_web_search", """{"query":"play"}""", """{"hits":1}"""),
            CompletedNativeToolTurn("tavily_extract", """{"urls":"[]"}""", """{"pages":1}"""),
        )
        val row = ChatMessage(
            role = Role.ASSISTANT, content = "Working",
            metadataJson = ConversationHistoryHandler.nativeToolTurnsMetadataJson(turns),
        )
        val messages = ConversationHistoryHandler.toInitialMessages(listOf(row)) { error("no image expected") }
        assertEquals(5, messages.size)
        assertEquals(LiteRtRole.MODEL, messages[0].role)
        assertEquals("", (messages[0].contents.contents.single() as Content.Text).text)
        assertEquals("tavily_web_search", messages[0].toolCalls.single().name)
        assertEquals(mapOf("query" to "play"), messages[0].toolCalls.single().arguments)
        assertEquals(LiteRtRole.TOOL, messages[1].role)
        val firstResult = messages[1].contents.contents.single() as Content.ToolResponse
        assertEquals("tavily_web_search", firstResult.name)
        assertEquals("""{"hits":1}""", firstResult.response)
        assertEquals(LiteRtRole.MODEL, messages[2].role)
        assertEquals("", (messages[2].contents.contents.single() as Content.Text).text)
        assertEquals("tavily_extract", messages[2].toolCalls.single().name)
        assertEquals(LiteRtRole.TOOL, messages[3].role)
        val secondResult = messages[3].contents.contents.single() as Content.ToolResponse
        assertEquals("tavily_extract", secondResult.name)
        assertEquals("""{"pages":1}""", secondResult.response)
        // Post-tool slice prose trails after the last tool result.
        assertEquals(LiteRtRole.MODEL, messages[4].role)
        assertEquals("Working", (messages[4].contents.contents.single() as Content.Text).text)
        assertTrue(messages[4].toolCalls.isEmpty())
    }

    @Test
    fun `assistant row with tool turns and blank content omits the trailing model message`() = runTest {
        val turns = listOf(CompletedNativeToolTurn("tavily_web_search", """{"query":"play"}""", """{"hits":1}"""))
        val row = ChatMessage(
            role = Role.ASSISTANT, content = "",
            metadataJson = ConversationHistoryHandler.nativeToolTurnsMetadataJson(turns),
        )
        val messages = ConversationHistoryHandler.toInitialMessages(listOf(row)) { error("no image expected") }
        assertEquals(2, messages.size)
        assertEquals(LiteRtRole.MODEL, messages[0].role)
        assertEquals("tavily_web_search", messages[0].toolCalls.single().name)
        assertEquals(LiteRtRole.TOOL, messages[1].role)
    }

    @Test
    fun `malformed native tool turn metadata yields a plain model message`() = runTest {
        val row = ChatMessage(
            role = Role.ASSISTANT, content = "Hi",
            metadataJson = """{"native_tool_turns":[{"name":"web_search"}]}""",
        )
        val messages = ConversationHistoryHandler.toInitialMessages(listOf(row)) { error("no image expected") }
        val message = messages.single()
        assertEquals(LiteRtRole.MODEL, message.role)
        assertEquals("Hi", (message.contents.contents.single() as Content.Text).text)
        assertTrue(message.toolCalls.isEmpty())
    }

    private suspend fun initialMessage(row: ChatMessage, calls: MutableList<String>): Message {
        val converter: suspend (String) -> ByteArray = { uri ->
            calls += uri
            "png:$uri".encodeToByteArray()
        }
        return ConversationHistoryHandler.toInitialMessages(listOf(row), converter).single()
    }

    private fun assertTextOnly(message: Message) {
        val contents = message.contents.contents
        assertEquals(1, contents.size)
        assertEquals("Hello", (contents.single() as Content.Text).text)
    }

    private companion object {
        const val URI_A: String = "content://media/photo-a"
        const val URI_B: String = "content://media/photo-b"
    }
}

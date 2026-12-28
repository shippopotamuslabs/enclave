package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationHistoryHandler
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Message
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

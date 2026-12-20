package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.usecase.FakeInferenceService
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.PinUsLocaleExtension
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Rehydrator-level pin for the "Sent at" metadata timestamp (ENC-791
 * slice 3). This single test proves [ChatHistoryRehydrator] attaches the
 * formatted timestamp as metadata in history reconstruction. It does not
 * pin the formatter output for both call sites: the shared definition
 * both [ChatHistoryRehydrator] and [ChatInferenceRequestPreparer]
 * delegate to is pinned directly by ChatDateTimeFormattingTest.
 * Instants are built as local date-times in the system zone so the pin
 * holds in any runner zone; the locale is pinned to US because the code
 * formats with the default locale.
 */
@Tag("characterization")
@ExtendWith(PinUsLocaleExtension::class)
class ChatSentAtTimestampCharacterizationTest {
    @Test
    fun `afternoon timestamp renders full weekday and month names`() =
        runTest {
            val content = sentAtContentFor(LocalDateTime.of(2026, 5, 26, 15, 44))

            assertEquals("hello\n\n[Metadata: Sent at Tuesday, May 26, 2026 at 3:44 PM]", content)
        }

    private suspend fun sentAtContentFor(dateTime: LocalDateTime): String {
        val createdAt = dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val priorUser =
            Message(
                id = MessageId("prior-user"),
                chatId = ChatId("chat"),
                content = Content(text = "hello"),
                role = Role.USER,
                createdAt = createdAt,
            )
        val repository = FakeMessagePort(initial = listOf(priorUser))
        val service = FakeInferenceService()
        ChatHistoryRehydrator(messageRepository = repository)(
            chatId = ChatId("chat"),
            userMessageId = MessageId("current-user"),
            assistantMessageId = MessageId("active-assistant"),
            service = service,
        )
        return service.getHistory().single().content
    }
}

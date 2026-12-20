package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.usecase.FakeInferenceService
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * Characterization pins for the "Sent at" metadata timestamp rendered by
 * [ChatHistoryRehydrator] (ENC-791 slice 3). [ChatInferenceRequestPreparer]
 * carries a byte-identical copy of the same formatter definition
 * ("EEEE, MMMM d, yyyy 'at' h:mm a", system zone, default locale); these
 * pins were written before the two copies were deduped onto one shared
 * definition, and they pin the shared output for both call sites.
 * Instants are built as local date-times in the system zone so the pins
 * hold in any runner zone; the locale is pinned to US because the code
 * formats with [Locale.getDefault].
 */
@Tag("characterization")
class ChatSentAtTimestampCharacterizationTest {
    private lateinit var originalLocale: Locale

    @BeforeEach
    fun pinLocale() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @AfterEach
    fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun `afternoon timestamp renders full weekday and month names`() =
        runTest {
            val content = sentAtContentFor(LocalDateTime.of(2026, 5, 26, 15, 44))

            assertEquals("hello\n\n[Metadata: Sent at Tuesday, May 26, 2026 at 3:44 PM]", content)
        }

    @Test
    fun `single digit day and hour render without zero padding`() =
        runTest {
            val content = sentAtContentFor(LocalDateTime.of(2026, 5, 5, 9, 3))

            assertEquals("hello\n\n[Metadata: Sent at Tuesday, May 5, 2026 at 9:03 AM]", content)
        }

    @Test
    fun `just after midnight renders 12 AM hour`() =
        runTest {
            val content = sentAtContentFor(LocalDateTime.of(2026, 1, 5, 0, 5))

            assertEquals("hello\n\n[Metadata: Sent at Monday, January 5, 2026 at 12:05 AM]", content)
        }

    @Test
    fun `noon renders 12 PM hour`() =
        runTest {
            val content = sentAtContentFor(LocalDateTime.of(2026, 1, 5, 12, 0))

            assertEquals("hello\n\n[Metadata: Sent at Monday, January 5, 2026 at 12:00 PM]", content)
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

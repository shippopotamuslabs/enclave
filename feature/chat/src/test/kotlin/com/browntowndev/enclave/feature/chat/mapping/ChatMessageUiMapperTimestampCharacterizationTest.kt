package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * Characterization pins for the chat message timestamp rendering
 * (ENC-791 slice 3), written before the formatter dedupe onto the shared
 * domain helper. Pins the "h:mm a" output in the system zone and default
 * locale (pinned to US here): midnight/noon AM/PM edges, single-digit
 * hours, and the blank rendering for null/zero timestamps.
 */
@Tag("characterization")
class ChatMessageUiMapperTimestampCharacterizationTest {
    private val mapper = ChatMessageUiMapper()
    private val displayNames = emptyMap<ModelType, ModelDisplayNameResult>()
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
    fun `just after midnight renders 12 AM hour`() {
        assertEquals("12:05 AM", timestampFor(LocalDateTime.of(2026, 1, 5, 0, 5)))
    }

    @Test
    fun `noon renders 12 PM hour`() {
        assertEquals("12:00 PM", timestampFor(LocalDateTime.of(2026, 1, 5, 12, 0)))
    }

    @Test
    fun `morning renders single digit hour without zero padding`() {
        assertEquals("9:03 AM", timestampFor(LocalDateTime.of(2026, 1, 5, 9, 3)))
    }

    @Test
    fun `late evening renders 11 PM hour`() {
        assertEquals("11:59 PM", timestampFor(LocalDateTime.of(2026, 1, 5, 23, 59)))
    }

    @Test
    fun `null timestamp renders blank`() {
        assertEquals("", timestampFor(null))
    }

    @Test
    fun `zero timestamp renders blank`() {
        assertEquals("", timestampFor(0L))
    }

    private fun timestampFor(dateTime: LocalDateTime): String =
        timestampFor(dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())

    private fun timestampFor(createdAt: Long?): String =
        mapper
            .map(
                Message(
                    id = MessageId("m-${createdAt ?: "null"}"),
                    chatId = ChatId("chat"),
                    content = Content(text = "hello"),
                    role = Role.USER,
                    createdAt = createdAt,
                ),
                displayNames,
            ).formattedTimestamp
}

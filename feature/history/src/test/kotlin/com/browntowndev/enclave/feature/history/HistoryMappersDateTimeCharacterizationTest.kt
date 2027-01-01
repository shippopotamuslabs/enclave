package com.browntowndev.enclave.feature.history

import com.browntowndev.enclave.core.testing.PinUsLocaleExtension
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date

/**
 * Characterization pins for [formatLastModified] via [Chat.toHistoryChat]
 * (ENC-791 slice 3). Written before the SimpleDateFormat-to-java.time /
 * formatter-dedupe work to pin the rendered strings the history list
 * already produces: AM/PM edges, single-digit hour/day, and the
 * other-year branch dropping the time entirely. Instants are built as
 * local date-times in the system zone so the pins hold in any runner zone;
 * the locale is pinned to US because the code formats with
 * the default locale.
 */
@Tag("characterization")
@ExtendWith(PinUsLocaleExtension::class)
class HistoryMappersDateTimeCharacterizationTest {
    @Test
    fun `today just after midnight renders 12 AM hour`() {
        val formatted = formattedFor(LocalDate.now().atTime(0, 5))

        assertEquals("Today, 12:05 AM", formatted)
    }

    @Test
    fun `today at noon renders 12 PM hour`() {
        val formatted = formattedFor(LocalDate.now().atTime(12, 0))

        assertEquals("Today, 12:00 PM", formatted)
    }

    @Test
    fun `today afternoon renders single digit hour`() {
        val formatted = formattedFor(LocalDate.now().atTime(13, 7))

        assertEquals("Today, 1:07 PM", formatted)
    }

    @Test
    fun `yesterday late evening renders 11 PM hour`() {
        val formatted = formattedFor(LocalDate.now().minusDays(1).atTime(23, 59))

        assertEquals("Yesterday, 11:59 PM", formatted)
    }

    @Test
    fun `same year older date renders month day and time without year`() {
        val today = LocalDate.now()
        val target =
            if (today.dayOfYear > 10) {
                LocalDate.of(today.year, 1, 5)
            } else {
                LocalDate.of(today.year, 2, 5)
            }
        val expectedPrefix = if (target.monthValue == 1) "Jan 5" else "Feb 5"

        val formatted = formattedFor(target.atTime(9, 3))

        assertEquals("$expectedPrefix, 9:03 AM", formatted)
    }

    @Test
    fun `other year date renders month day and year without time`() {
        // Mid-year of the previous year, never Dec 31: on Jan 1 the
        // previous Dec 31 is "yesterday", so the formatter takes the
        // Yesterday branch instead of the other-year branch. Jun 15 of
        // the previous year is neither today nor yesterday on any run
        // date (yesterday falls in the previous year only on Jan 1,
        // and is then Dec 31), so this target always exercises the
        // other-year branch.
        val target = LocalDate.of(LocalDate.now().year - 1, 6, 15)

        val formatted = formattedFor(target.atTime(23, 59))

        assertEquals("Jun 15, ${target.year}", formatted)
    }

    @Test
    fun `epoch renders in the other year branch`() {
        val formatted =
            Chat(
                id = ChatId("chat-1"),
                name = "Chat",
                created = Date(0),
                lastModified = Date(0),
                pinned = false,
                isSyncing = false,
            ).toHistoryChat().lastMessageDateTime

        // Epoch is Dec 31, 1969 in US zones and Jan 1, 1970 elsewhere; both
        // fall in the other-year branch relative to any realistic run date.
        assertEquals(
            true,
            formatted == "Dec 31, 1969" || formatted == "Jan 1, 1970",
            "Unexpected epoch rendering: $formatted",
        )
    }

    private fun formattedFor(dateTime: LocalDateTime): String {
        val instant = dateTime.atZone(ZoneId.systemDefault()).toInstant()
        return Chat(
            id = ChatId("chat-1"),
            name = "Chat",
            created = Date.from(instant),
            lastModified = Date.from(instant),
            pinned = false,
            isSyncing = false,
        ).toHistoryChat().lastMessageDateTime
    }
}

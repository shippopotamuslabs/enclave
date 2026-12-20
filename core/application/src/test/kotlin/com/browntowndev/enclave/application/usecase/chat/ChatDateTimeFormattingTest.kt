package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.PinUsLocaleExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Direct spec tests for [formatSentAtTimestamp], the shared definition
 * both chat call sites delegate to (ENC-791 slice 3). Instants are built
 * as local date-times in the system zone so the pins hold in any runner
 * zone; the locale is pinned to US because the code formats with the
 * default locale.
 */
@ExtendWith(PinUsLocaleExtension::class)
class ChatDateTimeFormattingTest {
    @Test
    fun `afternoon timestamp renders full weekday and month names`() {
        assertEquals(
            "Tuesday, May 26, 2026 at 3:44 PM",
            formatSentAtTimestamp(epochMilliFor(LocalDateTime.of(2026, 5, 26, 15, 44))),
        )
    }

    @Test
    fun `single digit day and hour render without zero padding`() {
        assertEquals(
            "Tuesday, May 5, 2026 at 9:03 AM",
            formatSentAtTimestamp(epochMilliFor(LocalDateTime.of(2026, 5, 5, 9, 3))),
        )
    }

    @Test
    fun `just after midnight renders 12 AM hour`() {
        assertEquals(
            "Monday, January 5, 2026 at 12:05 AM",
            formatSentAtTimestamp(epochMilliFor(LocalDateTime.of(2026, 1, 5, 0, 5))),
        )
    }

    @Test
    fun `noon renders 12 PM hour`() {
        assertEquals(
            "Monday, January 5, 2026 at 12:00 PM",
            formatSentAtTimestamp(epochMilliFor(LocalDateTime.of(2026, 1, 5, 12, 0))),
        )
    }

    private fun epochMilliFor(dateTime: LocalDateTime): Long =
        dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

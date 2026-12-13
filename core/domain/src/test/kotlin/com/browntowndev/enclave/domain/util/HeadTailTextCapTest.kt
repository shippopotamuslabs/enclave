package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HeadTailTextCapTest {
    @Test
    fun `text under cap is unchanged`() {
        val capped = capHeadTail("hello", capChars = 10)
        assertEquals("hello", capped.text)
        assertEquals(0, capped.omittedChars)
    }

    @Test
    fun `text exactly at cap is unchanged`() {
        val capped = capHeadTail("12345", capChars = 5)
        assertEquals("12345", capped.text)
        assertEquals(0, capped.omittedChars)
    }

    @Test
    fun `text over cap keeps head and tail with omitted marker`() {
        val capped = capHeadTail("a".repeat(40) + "b".repeat(40), capChars = 60)
        assertEquals(20, capped.omittedChars)
        assertTrue(capped.text.startsWith("a".repeat(40)), capped.text.take(50))
        assertTrue(capped.text.endsWith("b".repeat(20)), capped.text.takeLast(50))
        assertTrue(capped.text.contains("[... 20 characters omitted ...]"), capped.text)
    }
}

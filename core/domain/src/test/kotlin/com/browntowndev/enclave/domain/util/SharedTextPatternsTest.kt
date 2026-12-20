package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Spec tests for the shared text patterns (ENC-791). */
class SharedTextPatternsTest {
    @Test
    fun `whitespace regex splits on any whitespace run`() {
        assertEquals(
            listOf("a", "b", "c", "d"),
            "a  b\tc\nd".split(SharedTextPatterns.WHITESPACE_REGEX).filter { it.isNotEmpty() },
        )
        assertEquals(listOf(""), "".split(SharedTextPatterns.WHITESPACE_REGEX))
    }

    @Test
    fun `whitespace regex collapses mixed whitespace`() {
        assertEquals("a b c", "a \t b\nc".replace(SharedTextPatterns.WHITESPACE_REGEX, " "))
    }

    @Test
    fun `url regex matches a url up to the next whitespace`() {
        assertEquals(
            "see  end",
            "see https://example.com/a,b. end".replace(SharedTextPatterns.URL_REGEX, ""),
        )
        assertEquals(
            "see  end",
            "see http://example.com end".replace(SharedTextPatterns.URL_REGEX, ""),
        )
    }

    @Test
    fun `non alphanumeric regex matches punctuation but not letters digits or whitespace`() {
        assertEquals(
            "hello world",
            "hello,world".replace(SharedTextPatterns.NON_ALPHANUMERIC_OR_WHITESPACE_REGEX, " "),
        )
        assertEquals(
            "helloworld",
            "hello,world".replace(SharedTextPatterns.NON_ALPHANUMERIC_OR_WHITESPACE_REGEX, ""),
        )
        assertEquals("a b", "a b".replace(SharedTextPatterns.NON_ALPHANUMERIC_OR_WHITESPACE_REGEX, ""))
    }
}

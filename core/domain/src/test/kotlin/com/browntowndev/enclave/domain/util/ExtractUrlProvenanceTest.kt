package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ExtractUrlProvenanceTest {
    @Test
    fun `normalizeUrl lowercases scheme and host removes fragment and preserves query string`() {
        assertEquals(
            "https://example.com/docs/page?id=42&mode=raw",
            ExtractUrlProvenance.normalizeUrl("  HTTPS://Example.COM:443/docs/page?id=42&mode=raw#section-1  "),
        )
        assertEquals(
            "http://example.com",
            ExtractUrlProvenance.normalizeUrl("HTTP://EXAMPLE.COM:80/"),
        )
        assertEquals(
            "https://example.com:8443/path",
            ExtractUrlProvenance.normalizeUrl("https://example.com:8443/path#frag"),
        )
    }

    @Test
    fun `normalizeUrl rejects non http schemes userinfo and invalid inputs`() {
        assertNull(ExtractUrlProvenance.normalizeUrl(""))
        assertNull(ExtractUrlProvenance.normalizeUrl("   "))
        assertNull(ExtractUrlProvenance.normalizeUrl("file:///etc/passwd"))
        assertNull(ExtractUrlProvenance.normalizeUrl("javascript:alert(1)"))
        assertNull(ExtractUrlProvenance.normalizeUrl("https://user:pass@example.com/secret"))
        assertNull(ExtractUrlProvenance.normalizeUrl("https:///missing-host"))
        assertNull(ExtractUrlProvenance.normalizeUrl("not a url"))
    }

    @Test
    fun `extractHttpUrls extracts clean urls from prose with punctuation and parens`() {
        val text =
            "Check https://example.com/article?a=1, (https://foo.org/wiki/Bar_(baz)), " +
                "and http://sub.domain.test/path! Also ignore ftp://ignored.example.com."

        val extracted = ExtractUrlProvenance.extractHttpUrls(text)

        assertEquals(
            listOf(
                "https://example.com/article?a=1",
                "https://foo.org/wiki/Bar_(baz)",
                "http://sub.domain.test/path",
            ),
            extracted,
        )
    }
}

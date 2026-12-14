package com.browntowndev.enclave.domain.util.telemetry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class CorrelationIdGeneratorTest {
    @Test
    fun `generate produces XXXX-XXXX with hyphen after four chars`() {
        val id = CorrelationIdGenerator.generate(Random(42))

        assertEquals(9, id.length)
        assertEquals('-', id[4])
        assertEquals(4, id.indexOf('-'))
    }

    @Test
    fun `generate uses only the unambiguous alphabet`() {
        val generated = (0 until 500).map { CorrelationIdGenerator.generate(Random(it)) }
        val chars = generated.joinToString("").filter { it != '-' }

        assertTrue(chars.all { it in CorrelationIdGenerator.ALPHABET }, "unexpected char in $chars")
        assertTrue(chars.none { it in "0O1I" }, "ambiguous char leaked into generated ids")
        assertTrue(chars.all { it.isUpperCase() || it.isDigit() })
    }

    @Test
    fun `generate is deterministic for a seeded random source`() {
        assertEquals(
            CorrelationIdGenerator.generate(Random(7)),
            CorrelationIdGenerator.generate(Random(7)),
        )
    }

    @Test
    fun `generate varies across seeds`() {
        val ids = (0 until 50).map { CorrelationIdGenerator.generate(Random(it * 31L)) }.toSet()
        assertTrue(ids.size > 45, "expected varied ids, got ${ids.size} unique")
    }
}

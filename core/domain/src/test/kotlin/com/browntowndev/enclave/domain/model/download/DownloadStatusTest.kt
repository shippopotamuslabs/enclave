package com.browntowndev.enclave.domain.model.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Tests for DownloadStatus enum completeness.
 * Note: Tests verifying enum values equal themselves (e.g., assertEquals(IDLE, IDLE))
 * are tautological and have been removed per anti-reward-hacking rules.
 */
class DownloadStatusTest {
    @Test
    fun `enum has exactly eight values`() {
        assertEquals(8, DownloadStatus.entries.size)
    }
}

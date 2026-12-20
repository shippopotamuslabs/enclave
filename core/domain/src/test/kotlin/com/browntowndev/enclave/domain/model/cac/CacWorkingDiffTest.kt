package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacWorkingDiffTest {
    private val dirtyFile =
        CacWorkingDiffFile(
            path = "README.md",
            oldPath = null,
            status = CacWorkingDiffFileStatus.MODIFIED,
            additions = 1,
            deletions = 1,
            binary = false,
            unifiedDiff = "diff",
            hunks = emptyList(),
            truncated = false,
        )

    @Test
    fun `clean is true only when files is empty`() {
        val clean =
            CacWorkingDiff(
                sessionId = "session-1",
                baseRef = "aaa",
                baseSha = "aaa",
                headSha = "aaa",
                clean = true,
                truncated = false,
                fileMaxBytes = 65536,
                totalMaxBytes = 524288,
                files = emptyList(),
            )
        assertTrue(clean.clean)
        assertEquals(emptyList<CacWorkingDiffFile>(), clean.files)
    }

    @Test
    fun `inconsistent clean or truncated flags are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            CacWorkingDiff(
                sessionId = "session-1",
                baseRef = "aaa",
                baseSha = "aaa",
                headSha = "bbb",
                clean = true,
                truncated = false,
                fileMaxBytes = 65536,
                totalMaxBytes = 524288,
                files = listOf(dirtyFile),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            CacWorkingDiff(
                sessionId = "session-1",
                baseRef = "aaa",
                baseSha = "aaa",
                headSha = "aaa",
                clean = true,
                truncated = true,
                fileMaxBytes = 65536,
                totalMaxBytes = 524288,
                files = emptyList(),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            CacWorkingDiff(
                sessionId = " ",
                baseRef = "aaa",
                baseSha = "aaa",
                headSha = "aaa",
                clean = true,
                truncated = false,
                fileMaxBytes = 65536,
                totalMaxBytes = 524288,
                files = emptyList(),
            )
        }
    }
}

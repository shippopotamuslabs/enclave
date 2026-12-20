package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacWorkingDiffUiMapperTest {
    @Test
    fun `clean fixture maps to Clean and never Ready`() {
        val ui = CacWorkingDiffFixtures.cleanDiff.toLoadUi()
        assertTrue(ui is CacWorkingDiffLoadUi.Clean)
        assertEquals(CacWorkingDiffFixtures.BASE_SHA, (ui as CacWorkingDiffLoadUi.Clean).baseSha)
    }

    @Test
    fun `dirty and truncated fixtures map onto file list and diffs`() {
        val dirty = CacWorkingDiffFixtures.dirtyDiff.toLoadUi(expandedPaths = setOf("README.md"))
        assertTrue(dirty is CacWorkingDiffLoadUi.Ready)
        val ready = dirty as CacWorkingDiffLoadUi.Ready
        assertFalse(ready.truncated)
        assertEquals(2, ready.files.size)
        assertTrue(ready.diffs.single { it.path == "README.md" }.expanded)

        val truncated = CacWorkingDiffFixtures.truncatedDiff.toLoadUi() as CacWorkingDiffLoadUi.Ready
        assertTrue(truncated.truncated)
        assertTrue(truncated.diffs.single().truncated)
    }
}

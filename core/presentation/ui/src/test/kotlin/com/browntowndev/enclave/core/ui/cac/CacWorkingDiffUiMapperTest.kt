package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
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
        assertTrue(truncated.diffs.single().hunks.isEmpty())
    }

    @Test
    fun `rename with a distinct old path maps to Renamed`() {
        val renamed =
            CacWorkingDiffFixtures.dirtyFile.copy(
                path = "README.md",
                oldPath = "README.old.md",
                status = CacWorkingDiffFileStatus.MODIFIED,
            )
        val ui = renamed.toFileUi()
        assertEquals(GitHubPrFileStatusUi.Renamed, ui.status)
        assertEquals("README.old.md", ui.previousPath)
    }

    @Test
    fun `old path equal to path is not treated as a rename`() {
        val ui =
            CacWorkingDiffFixtures.dirtyFile.copy(oldPath = CacWorkingDiffFixtures.dirtyFile.path)
                .toFileUi()
        assertEquals(GitHubPrFileStatusUi.Modified, ui.status)
        assertNull(ui.previousPath)
    }

    @Test
    fun `binary file with no hunks stays inspectable`() {
        val binary =
            CacWorkingDiffFixtures.dirtyFile.copy(
                binary = true,
                unifiedDiff = "Binary files a/logo.png and b/logo.png differ",
                hunks = emptyList(),
            )
        val ui = binary.toDiffUi(expanded = true)
        assertEquals(1, ui.hunks.size)
        assertEquals("Binary file", ui.hunks.single().header)
        assertTrue(ui.hunks.single().lines.single().text.contains("Binary files"))
    }
}

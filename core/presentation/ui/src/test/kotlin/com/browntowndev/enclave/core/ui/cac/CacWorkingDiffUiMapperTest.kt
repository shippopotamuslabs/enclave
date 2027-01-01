package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.DiffHunk
import com.browntowndev.enclave.domain.model.cac.DiffLine
import com.browntowndev.enclave.domain.model.cac.DiffLineKind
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
    fun `short SHA is the first seven chars of the base SHA`() {
        val clean = CacWorkingDiffFixtures.cleanDiff.toLoadUi() as CacWorkingDiffLoadUi.Clean
        assertEquals("aaaaaaa", clean.baseShaShort)
        val ready = CacWorkingDiffFixtures.dirtyDiff.toLoadUi() as CacWorkingDiffLoadUi.Ready
        assertEquals(CacWorkingDiffFixtures.BASE_SHA.take(7), ready.baseShaShort)
        val shortBase = CacWorkingDiffFixtures.dirtyDiff.copy(baseSha = "9bbbc610deadbeef")
        assertEquals("9bbbc61", (shortBase.toLoadUi() as CacWorkingDiffLoadUi.Ready).baseShaShort)
    }

    @Test
    fun `dirty and truncated fixtures map onto unified rows`() {
        val dirty = CacWorkingDiffFixtures.dirtyDiff.toLoadUi(expandedPaths = setOf("README.md"))
        assertTrue(dirty is CacWorkingDiffLoadUi.Ready)
        val ready = dirty as CacWorkingDiffLoadUi.Ready
        assertFalse(ready.truncated)
        assertEquals(2, ready.rows.size)
        assertTrue(ready.rows.single { it.path == "README.md" }.expanded)
        assertEquals(3, ready.additions)
        assertEquals(1, ready.deletions)

        val truncated = CacWorkingDiffFixtures.truncatedDiff.toLoadUi() as CacWorkingDiffLoadUi.Ready
        assertTrue(truncated.truncated)
        assertTrue(truncated.rows.single().truncated)
        assertTrue(truncated.rows.single().hunks.isEmpty())
    }

    @Test
    fun `rows carry file name directory status and counts`() {
        val ready = CacWorkingDiffFixtures.dirtyDiff.toLoadUi() as CacWorkingDiffLoadUi.Ready
        val added = ready.rows.single { it.path == "core/domain/CacWorkingDiff.kt" }
        assertEquals("CacWorkingDiff.kt", added.fileName)
        assertEquals("core/domain", added.directory)
        assertEquals(GitHubPrFileStatusUi.Added, added.status)
        assertEquals(2, added.additions)
        assertEquals(0, added.deletions)

        val readme = ready.rows.single { it.path == "README.md" }
        assertEquals("README.md", readme.fileName)
        assertNull(readme.directory)
        assertEquals(GitHubPrFileStatusUi.Modified, readme.status)
    }

    @Test
    fun `rename with a distinct old path maps to Renamed`() {
        val renamed =
            CacWorkingDiffFixtures.dirtyFile.copy(
                path = "README.md",
                oldPath = "README.old.md",
                status = CacWorkingDiffFileStatus.MODIFIED,
            )
        val ui = renamed.toRowUi()
        assertEquals(GitHubPrFileStatusUi.Renamed, ui.status)
        assertEquals("README.old.md", ui.previousPath)
    }

    @Test
    fun `old path equal to path is not treated as a rename`() {
        val ui =
            CacWorkingDiffFixtures.dirtyFile.copy(oldPath = CacWorkingDiffFixtures.dirtyFile.path)
                .toRowUi()
        assertEquals(GitHubPrFileStatusUi.Modified, ui.status)
        assertNull(ui.previousPath)
    }

    @Test
    fun `binary file with no hunks stays inspectable without line numbers`() {
        val binary =
            CacWorkingDiffFixtures.dirtyFile.copy(
                binary = true,
                unifiedDiff = "Binary files a/logo.png and b/logo.png differ",
                hunks = emptyList(),
            )
        val ui = binary.toRowUi(expanded = true)
        assertEquals(1, ui.hunks.size)
        assertEquals("Binary file", ui.hunks.single().header)
        assertTrue(ui.hunks.single().lines.single().text.contains("Binary files"))
        assertNull(ui.hunks.single().lines.single().oldLineNumber)
        assertNull(ui.hunks.single().lines.single().newLineNumber)
    }

    @Test
    fun `line numbers derive from hunk headers across hunks`() {
        val file =
            CacWorkingDiffFixtures.dirtyFile.copy(
                hunks =
                    listOf(
                        DiffHunk(
                            "@@ -42,9 +42,7 @@ class X",
                            listOf(
                                DiffLine(DiffLineKind.CONTEXT, "context a"),
                                DiffLine(DiffLineKind.REMOVED, "old a"),
                                DiffLine(DiffLineKind.REMOVED, "old b"),
                                DiffLine(DiffLineKind.ADDED, "new a"),
                                DiffLine(DiffLineKind.ADDED, "new b"),
                                DiffLine(DiffLineKind.CONTEXT, "context b"),
                                DiffLine(DiffLineKind.CONTEXT, "context c"),
                            ),
                        ),
                        DiffHunk(
                            "@@ -100 +100 @@ func",
                            listOf(
                                DiffLine(DiffLineKind.ADDED, "inserted"),
                                DiffLine(DiffLineKind.CONTEXT, "after"),
                            ),
                        ),
                    ),
            )
        val rows = file.toRowUi().hunks
        assertEquals(2, rows.size)
        val first = rows[0].lines
        assertEquals(42 to 42, first[0].oldLineNumber to first[0].newLineNumber)
        assertEquals(43 to null, first[1].oldLineNumber to first[1].newLineNumber)
        assertEquals(44 to null, first[2].oldLineNumber to first[2].newLineNumber)
        assertEquals(null to 43, first[3].oldLineNumber to first[3].newLineNumber)
        assertEquals(null to 44, first[4].oldLineNumber to first[4].newLineNumber)
        assertEquals(45 to 45, first[5].oldLineNumber to first[5].newLineNumber)
        assertEquals(46 to 46, first[6].oldLineNumber to first[6].newLineNumber)
        // Omitted counts mean one line; starts are independent per hunk.
        val second = rows[1].lines
        assertEquals(null to 100, second[0].oldLineNumber to second[0].newLineNumber)
        assertEquals(100 to 101, second[1].oldLineNumber to second[1].newLineNumber)
    }

    @Test
    fun `header parse handles offsets and rejects fallback headers`() {
        assertEquals(42 to 42, parseHunkHeader("@@ -42,9 +42,7 @@ class X"))
        assertEquals(0 to 1, parseHunkHeader("@@ -0,0 +1,2 @@"))
        assertEquals(100 to 100, parseHunkHeader("@@ -100 +100 @@ func"))
        assertNull(parseHunkHeader("Binary file"))
        assertNull(parseHunkHeader("Diff"))
    }
}

package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.GitHubDiffLineKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacUnifiedDiffParserTest {
    @Test
    fun `parses hunk header and added removed context lines`() {
        val hunks =
            parseUnifiedDiff(
                """
                diff --git a/README.md b/README.md
                --- a/README.md
                +++ b/README.md
                @@ -1,3 +1,3 @@
                 # Enclave
                -old line
                +new line
                """.trimIndent(),
            )
        assertEquals(1, hunks.size)
        assertEquals("@@ -1,3 +1,3 @@", hunks[0].header)
        assertEquals(GitHubDiffLineKind.CONTEXT, hunks[0].lines[0].kind)
        assertEquals("# Enclave", hunks[0].lines[0].text)
        assertEquals(1, hunks[0].lines[0].oldLineNumber)
        assertEquals(GitHubDiffLineKind.REMOVED, hunks[0].lines[1].kind)
        assertEquals("old line", hunks[0].lines[1].text)
        assertEquals(GitHubDiffLineKind.ADDED, hunks[0].lines[2].kind)
        assertEquals("new line", hunks[0].lines[2].text)
        assertEquals(2, hunks[0].lines[2].newLineNumber)
        assertEquals(3, hunks[0].lines.size)
    }

    @Test
    fun `blank or header-only diffs yield no hunks`() {
        assertTrue(parseUnifiedDiff("").isEmpty())
        assertTrue(parseUnifiedDiff("diff --git a/x b/x\nBinary files differ").isEmpty())
    }
}

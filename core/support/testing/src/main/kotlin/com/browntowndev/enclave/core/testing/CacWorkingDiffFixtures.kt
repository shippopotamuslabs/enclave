package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.DiffHunk
import com.browntowndev.enclave.domain.model.cac.DiffLine
import com.browntowndev.enclave.domain.model.cac.DiffLineKind

/** Deterministic CAC working-diff fixtures for ENC-1070 fakes, tests, and UI. */
object CacWorkingDiffFixtures {
    const val SESSION_ID = "session-diff-1"
    const val CLEAN_SESSION_ID = "session-diff-clean"
    const val TRUNCATED_SESSION_ID = "session-diff-truncated"
    const val CHAT_ID = "chat-diff-1"
    const val CLEAN_CHAT_ID = "chat-diff-clean"
    const val BASE_SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    const val HEAD_SHA = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
    const val FILE_MAX_BYTES = 65536
    const val TOTAL_MAX_BYTES = 524288

    val dirtyFile =
        CacWorkingDiffFile(
            path = "README.md",
            oldPath = null,
            status = CacWorkingDiffFileStatus.MODIFIED,
            additions = 1,
            deletions = 1,
            binary = false,
            unifiedDiff =
                """
                diff --git a/README.md b/README.md
                --- a/README.md
                +++ b/README.md
                @@ -1,3 +1,3 @@
                 # Enclave
                -old line
                +new line
                """.trimIndent(),
            hunks =
                listOf(
                    DiffHunk(
                        "@@ -1,3 +1,3 @@",
                        listOf(
                            DiffLine(DiffLineKind.CONTEXT, "# Enclave", 1, 1),
                            DiffLine(DiffLineKind.REMOVED, "old line", oldLineNumber = 2),
                            DiffLine(DiffLineKind.ADDED, "new line", newLineNumber = 2),
                        ),
                    ),
                ),
            truncated = false,
        )

    val addedFile =
        CacWorkingDiffFile(
            path = "core/domain/CacWorkingDiff.kt",
            oldPath = null,
            status = CacWorkingDiffFileStatus.ADDED,
            additions = 2,
            deletions = 0,
            binary = false,
            unifiedDiff =
                """
                diff --git a/core/domain/CacWorkingDiff.kt b/core/domain/CacWorkingDiff.kt
                --- /dev/null
                +++ b/core/domain/CacWorkingDiff.kt
                @@ -0,0 +1,2 @@
                +package cac
                +data class CacWorkingDiff
                """.trimIndent(),
            hunks =
                listOf(
                    DiffHunk(
                        "@@ -0,0 +1,2 @@",
                        listOf(
                            DiffLine(DiffLineKind.ADDED, "package cac", newLineNumber = 1),
                            DiffLine(DiffLineKind.ADDED, "data class CacWorkingDiff", newLineNumber = 2),
                        ),
                    ),
                ),
            truncated = false,
        )

    val truncatedFile =
        dirtyFile.copy(
            unifiedDiff = "",
            hunks = emptyList(),
            truncated = true,
        )

    val dirtyDiff =
        CacWorkingDiff(
            sessionId = SESSION_ID,
            baseRef = BASE_SHA,
            baseSha = BASE_SHA,
            headSha = HEAD_SHA,
            truncated = false,
            fileMaxBytes = FILE_MAX_BYTES,
            totalMaxBytes = TOTAL_MAX_BYTES,
            files = listOf(addedFile, dirtyFile).sortedBy { it.path },
        )

    val cleanDiff =
        CacWorkingDiff(
            sessionId = CLEAN_SESSION_ID,
            baseRef = BASE_SHA,
            baseSha = BASE_SHA,
            headSha = BASE_SHA,
            truncated = false,
            fileMaxBytes = FILE_MAX_BYTES,
            totalMaxBytes = TOTAL_MAX_BYTES,
            files = emptyList(),
        )

    val truncatedDiff =
        CacWorkingDiff(
            sessionId = TRUNCATED_SESSION_ID,
            baseRef = BASE_SHA,
            baseSha = BASE_SHA,
            headSha = HEAD_SHA,
            truncated = true,
            fileMaxBytes = FILE_MAX_BYTES,
            totalMaxBytes = TOTAL_MAX_BYTES,
            files = listOf(truncatedFile),
        )
}

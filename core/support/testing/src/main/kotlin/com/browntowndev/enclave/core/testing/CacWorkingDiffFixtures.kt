package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.GitHubDiffHunk
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLine
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLineKind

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
                    GitHubDiffHunk(
                        "@@ -1,3 +1,3 @@",
                        listOf(
                            GitHubDiffLine(GitHubDiffLineKind.CONTEXT, "# Enclave", 1, 1),
                            GitHubDiffLine(GitHubDiffLineKind.REMOVED, "old line", oldLineNumber = 2),
                            GitHubDiffLine(GitHubDiffLineKind.ADDED, "new line", newLineNumber = 2),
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
                    GitHubDiffHunk(
                        "@@ -0,0 +1,2 @@",
                        listOf(
                            GitHubDiffLine(GitHubDiffLineKind.ADDED, "package cac", newLineNumber = 1),
                            GitHubDiffLine(GitHubDiffLineKind.ADDED, "data class CacWorkingDiff", newLineNumber = 2),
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
            clean = false,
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
            clean = true,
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
            clean = false,
            truncated = true,
            fileMaxBytes = FILE_MAX_BYTES,
            totalMaxBytes = TOTAL_MAX_BYTES,
            files = listOf(truncatedFile),
        )
}

package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.DiffHunk
import com.browntowndev.enclave.domain.model.cac.DiffLine
import com.browntowndev.enclave.domain.model.cac.DiffLineKind
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFile
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFileStatus

/** File-name segment of [path] (after the last `/`; the whole path at root). */
internal fun fileNameOf(path: String): String = path.substringAfterLast('/')

/** Directory prefix of [path] (before the last `/`), or null at root. */
internal fun directoryOf(path: String): String? = path.substringBeforeLast('/', "").takeIf { it.isNotBlank() }

/** Joins one PR file entry with its diff (if any) into a unified row (ENC-1427). */
fun GitHubPullRequestFile.toRowUi(
    diff: GitHubFileDiff?,
    expanded: Boolean = false,
): GitHubPrFileDiffRowUi =
    GitHubPrFileDiffRowUi(
        path = path,
        fileName = fileNameOf(path),
        directory = directoryOf(path),
        previousPath = previousPath,
        status = status.toUi(),
        additions = additions,
        deletions = deletions,
        expanded = expanded,
        truncated = diff?.truncated ?: false,
        hunks = diff?.hunks?.map { it.toUi() } ?: emptyList(),
    )

/** Unified row for a diff with no matching file entry (ENC-1427): counts derive from hunk lines. */
fun GitHubFileDiff.toRowUi(expanded: Boolean = false): GitHubPrFileDiffRowUi =
    GitHubPrFileDiffRowUi(
        path = path,
        fileName = fileNameOf(path),
        directory = directoryOf(path),
        status = GitHubPrFileStatusUi.Modified,
        additions = hunks.sumOf { hunk -> hunk.lines.count { it.kind == DiffLineKind.ADDED } },
        deletions = hunks.sumOf { hunk -> hunk.lines.count { it.kind == DiffLineKind.REMOVED } },
        expanded = expanded,
        truncated = truncated,
        hunks = hunks.map { it.toUi() },
    )

private fun GitHubPullRequestFileStatus.toUi(): GitHubPrFileStatusUi =
    when (this) {
        GitHubPullRequestFileStatus.ADDED -> GitHubPrFileStatusUi.Added
        GitHubPullRequestFileStatus.REMOVED -> GitHubPrFileStatusUi.Removed
        GitHubPullRequestFileStatus.MODIFIED -> GitHubPrFileStatusUi.Modified
        GitHubPullRequestFileStatus.RENAMED -> GitHubPrFileStatusUi.Renamed
        GitHubPullRequestFileStatus.COPIED -> GitHubPrFileStatusUi.Copied
        GitHubPullRequestFileStatus.CHANGED -> GitHubPrFileStatusUi.Changed
        GitHubPullRequestFileStatus.UNCHANGED -> GitHubPrFileStatusUi.Unchanged
    }

private val hunkHeaderRegex = Regex("""@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@""")

/** (oldStart, newStart) parsed from a hunk header, or null for fallback headers. */
internal fun parseHunkHeader(header: String): Pair<Int, Int>? =
    hunkHeaderRegex.find(header)?.let { match ->
        val oldStart = match.groupValues[1].toIntOrNull()
        val newStart = match.groupValues[2].toIntOrNull()
        if (oldStart != null && newStart != null) oldStart to newStart else null
    }

/**
 * Maps a hunk, deriving line numbers from its header (ENC-1427): context
 * lines advance both tracks, removals the old track, additions the new
 * track. Headers that do not parse (binary/fallback) keep any numbers
 * the domain lines already carry.
 */
internal fun DiffHunk.toUi(): GitHubPrDiffHunkUi {
    val starts = parseHunkHeader(header)
    var oldNumber = starts?.first
    var newNumber = starts?.second
    val mapped =
        lines.map { line ->
            if (starts == null) {
                line.toUi()
            } else {
                val (lineOld, lineNew) =
                    when (line.kind) {
                        DiffLineKind.CONTEXT -> {
                            val pair = oldNumber to newNumber
                            oldNumber = oldNumber?.plus(1)
                            newNumber = newNumber?.plus(1)
                            pair
                        }
                        DiffLineKind.REMOVED -> {
                            val number = oldNumber
                            oldNumber = oldNumber?.plus(1)
                            number to null
                        }
                        DiffLineKind.ADDED -> {
                            val number = newNumber
                            newNumber = newNumber?.plus(1)
                            null to number
                        }
                    }
                GitHubPrDiffLineUi(
                    kind = line.kind.toUi(),
                    text = line.text,
                    oldLineNumber = lineOld,
                    newLineNumber = lineNew,
                )
            }
        }
    return GitHubPrDiffHunkUi(header = header, lines = mapped)
}

internal fun DiffLine.toUi(): GitHubPrDiffLineUi =
    GitHubPrDiffLineUi(
        kind = kind.toUi(),
        text = text,
        oldLineNumber = oldLineNumber,
        newLineNumber = newLineNumber,
    )

private fun DiffLineKind.toUi(): GitHubPrDiffLineKindUi =
    when (this) {
        DiffLineKind.CONTEXT -> GitHubPrDiffLineKindUi.Context
        DiffLineKind.ADDED -> GitHubPrDiffLineKindUi.Added
        DiffLineKind.REMOVED -> GitHubPrDiffLineKindUi.Removed
    }

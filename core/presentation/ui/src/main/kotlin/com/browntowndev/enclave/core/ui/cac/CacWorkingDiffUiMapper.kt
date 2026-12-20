package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.DiffHunk
import com.browntowndev.enclave.domain.model.cac.DiffLine
import com.browntowndev.enclave.domain.model.cac.DiffLineKind
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff

/** Maps a daemon working diff onto Slice 2 file-list and diff-viewer models. */
fun CacWorkingDiff.toLoadUi(expandedPaths: Set<String> = emptySet()): CacWorkingDiffLoadUi =
    if (clean) {
        CacWorkingDiffLoadUi.Clean(baseSha)
    } else {
        CacWorkingDiffLoadUi.Ready(
            baseSha = baseSha,
            truncated = truncated,
            files = files.map { it.toFileUi() },
            diffs = files.map { it.toDiffUi(expanded = it.path in expandedPaths) },
        )
    }

fun CacWorkingDiffFile.toFileUi(): GitHubPrFileUi {
    val renamedFrom = oldPath?.takeIf { it != path }
    return GitHubPrFileUi(
        path = path,
        status =
            if (renamedFrom != null) {
                GitHubPrFileStatusUi.Renamed
            } else {
                when (status) {
                    CacWorkingDiffFileStatus.ADDED -> GitHubPrFileStatusUi.Added
                    CacWorkingDiffFileStatus.DELETED -> GitHubPrFileStatusUi.Removed
                    CacWorkingDiffFileStatus.MODIFIED -> GitHubPrFileStatusUi.Modified
                }
            },
        additions = additions,
        deletions = deletions,
        previousPath = renamedFrom,
    )
}

fun CacWorkingDiffFile.toDiffUi(expanded: Boolean = false): GitHubPrFileDiffUi =
    GitHubFileDiff(
        path = path,
        hunks = displayHunks(),
        truncated = truncated,
    ).toUi().copy(expanded = expanded)

private fun CacWorkingDiffFile.displayHunks(): List<DiffHunk> =
    when {
        hunks.isNotEmpty() -> hunks
        binary || unifiedDiff.isNotBlank() -> listOf(inspectableFallbackHunk())
        else -> hunks
    }

private fun CacWorkingDiffFile.inspectableFallbackHunk(): DiffHunk {
    val source =
        unifiedDiff.ifBlank {
            if (binary) "Binary file" else "No textual diff"
        }
    return DiffHunk(
        header = if (binary) "Binary file" else "Diff",
        lines = source.lineSequence().map { DiffLine(DiffLineKind.CONTEXT, it) }.toList(),
    )
}

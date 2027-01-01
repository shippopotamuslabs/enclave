package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.DiffHunk
import com.browntowndev.enclave.domain.model.cac.DiffLine
import com.browntowndev.enclave.domain.model.cac.DiffLineKind

/** Maps a daemon working diff onto unified file-diff rows (ENC-1427). */
fun CacWorkingDiff.toLoadUi(expandedPaths: Set<String> = emptySet()): CacWorkingDiffLoadUi =
    if (clean) {
        CacWorkingDiffLoadUi.Clean(baseSha)
    } else {
        CacWorkingDiffLoadUi.Ready(
            baseSha = baseSha,
            truncated = truncated,
            rows = files.map { it.toRowUi(expanded = it.path in expandedPaths) },
        )
    }

/** Maps one working-diff file onto its unified row (ENC-1427). */
fun CacWorkingDiffFile.toRowUi(expanded: Boolean = false): GitHubPrFileDiffRowUi {
    val renamedFrom = oldPath?.takeIf { it != path }
    return GitHubPrFileDiffRowUi(
        path = path,
        fileName = fileNameOf(path),
        directory = directoryOf(path),
        previousPath = renamedFrom,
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
        expanded = expanded,
        truncated = truncated,
        hunks = displayHunks().map { it.toUi() },
    )
}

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

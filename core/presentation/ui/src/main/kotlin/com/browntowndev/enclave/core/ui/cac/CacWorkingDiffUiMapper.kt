package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.GitHubDiffHunk
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLine
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLineKind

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

fun CacWorkingDiffFile.toFileUi(): GitHubPrFileUi =
    GitHubPrFileUi(
        path = path,
        status =
            when (status) {
                CacWorkingDiffFileStatus.ADDED -> GitHubPrFileStatusUi.Added
                CacWorkingDiffFileStatus.DELETED -> GitHubPrFileStatusUi.Removed
                CacWorkingDiffFileStatus.MODIFIED -> GitHubPrFileStatusUi.Modified
            },
        additions = additions,
        deletions = deletions,
        previousPath = oldPath,
    )

fun CacWorkingDiffFile.toDiffUi(expanded: Boolean = false): GitHubPrFileDiffUi =
    GitHubPrFileDiffUi(
        path = path,
        hunks = hunks.map { it.toWorkingDiffHunkUi() },
        truncated = truncated,
        expanded = expanded,
    )

private fun GitHubDiffHunk.toWorkingDiffHunkUi(): GitHubPrDiffHunkUi =
    GitHubPrDiffHunkUi(header = header, lines = lines.map { it.toWorkingDiffLineUi() })

private fun GitHubDiffLine.toWorkingDiffLineUi(): GitHubPrDiffLineUi =
    GitHubPrDiffLineUi(
        kind =
            when (kind) {
                GitHubDiffLineKind.CONTEXT -> GitHubPrDiffLineKindUi.Context
                GitHubDiffLineKind.ADDED -> GitHubPrDiffLineKindUi.Added
                GitHubDiffLineKind.REMOVED -> GitHubPrDiffLineKindUi.Removed
            },
        text = text,
        oldLineNumber = oldLineNumber,
        newLineNumber = newLineNumber,
    )

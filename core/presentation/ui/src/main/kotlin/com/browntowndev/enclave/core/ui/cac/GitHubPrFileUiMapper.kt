package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.DiffHunk
import com.browntowndev.enclave.domain.model.cac.DiffLine
import com.browntowndev.enclave.domain.model.cac.DiffLineKind
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFile
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFileStatus

fun GitHubPullRequestFile.toUi(): GitHubPrFileUi =
    GitHubPrFileUi(
        path = path,
        status = status.toUi(),
        additions = additions,
        deletions = deletions,
        previousPath = previousPath,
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

fun GitHubFileDiff.toUi(): GitHubPrFileDiffUi =
    GitHubPrFileDiffUi(
        path = path,
        hunks = hunks.map { it.toUi() },
        truncated = truncated,
    )

internal fun DiffHunk.toUi(): GitHubPrDiffHunkUi =
    GitHubPrDiffHunkUi(header = header, lines = lines.map { it.toUi() })

internal fun DiffLine.toUi(): GitHubPrDiffLineUi =
    GitHubPrDiffLineUi(
        kind =
            when (kind) {
                DiffLineKind.CONTEXT -> GitHubPrDiffLineKindUi.Context
                DiffLineKind.ADDED -> GitHubPrDiffLineKindUi.Added
                DiffLineKind.REMOVED -> GitHubPrDiffLineKindUi.Removed
            },
        text = text,
        oldLineNumber = oldLineNumber,
        newLineNumber = newLineNumber,
    )

package com.browntowndev.enclave.domain.model.cac

enum class GitHubPullRequestFileStatus { ADDED, REMOVED, MODIFIED, RENAMED, COPIED, CHANGED, UNCHANGED }

data class GitHubPullRequestFile(
    val path: String,
    val status: GitHubPullRequestFileStatus,
    val additions: Int,
    val deletions: Int,
    val previousPath: String? = null,
)

enum class DiffLineKind { CONTEXT, ADDED, REMOVED }

data class DiffLine(
    val kind: DiffLineKind,
    val text: String,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null,
)

data class DiffHunk(
    val header: String,
    val lines: List<DiffLine>,
)

typealias GitHubDiffLineKind = DiffLineKind
typealias GitHubDiffLine = DiffLine
typealias GitHubDiffHunk = DiffHunk

data class GitHubFileDiff(
    val path: String,
    val hunks: List<DiffHunk>,
    val truncated: Boolean,
)

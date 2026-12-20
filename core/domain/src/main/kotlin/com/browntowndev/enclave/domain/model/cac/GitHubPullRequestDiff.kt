package com.browntowndev.enclave.domain.model.cac

enum class GitHubPullRequestFileStatus { ADDED, REMOVED, MODIFIED, RENAMED, COPIED, CHANGED, UNCHANGED }

data class GitHubPullRequestFile(
    val path: String,
    val status: GitHubPullRequestFileStatus,
    val additions: Int,
    val deletions: Int,
    val previousPath: String? = null,
)

enum class GitHubDiffLineKind { CONTEXT, ADDED, REMOVED }

data class GitHubDiffLine(
    val kind: GitHubDiffLineKind,
    val text: String,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null,
)

data class GitHubDiffHunk(
    val header: String,
    val lines: List<GitHubDiffLine>,
)

data class GitHubFileDiff(
    val path: String,
    val hunks: List<GitHubDiffHunk>,
    val truncated: Boolean,
)

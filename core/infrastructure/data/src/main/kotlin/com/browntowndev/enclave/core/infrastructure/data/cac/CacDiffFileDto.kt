package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFile
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFileStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** Shared CAC file-diff wire shape used by working-diff and pull-request payloads. */
@Serializable
internal data class CacDiffFileDto(
    val path: String,
    @SerialName("old_path") val oldPath: String? = null,
    val status: String,
    val additions: Int = 0,
    val deletions: Int = 0,
    val binary: Boolean = false,
    val diff: String = "",
    val truncated: Boolean = false,
)

internal fun CacDiffFileDto.toPullRequestFile(): GitHubPullRequestFile =
    GitHubPullRequestFile(
        path = path,
        status = status.toFileStatus(),
        additions = additions,
        deletions = deletions,
        previousPath = oldPath,
    )

internal fun CacDiffFileDto.toPullRequestDiff(): GitHubFileDiff =
    GitHubFileDiff(
        path = path,
        hunks = parseUnifiedDiff(diff),
        truncated = truncated,
    )

internal fun CacDiffFileDto.toWorkingDiffFile(): CacWorkingDiffFile =
    CacWorkingDiffFile(
        path = path,
        oldPath = oldPath,
        status = status.toWorkingDiffFileStatus(),
        additions = additions,
        deletions = deletions,
        binary = binary,
        unifiedDiff = diff,
        hunks = parseUnifiedDiff(diff),
        truncated = truncated,
    )

private fun String.toFileStatus(): GitHubPullRequestFileStatus =
    when (this) {
        "added" -> GitHubPullRequestFileStatus.ADDED
        "removed" -> GitHubPullRequestFileStatus.REMOVED
        "modified" -> GitHubPullRequestFileStatus.MODIFIED
        "renamed" -> GitHubPullRequestFileStatus.RENAMED
        "copied" -> GitHubPullRequestFileStatus.COPIED
        "changed" -> GitHubPullRequestFileStatus.CHANGED
        "unchanged" -> GitHubPullRequestFileStatus.UNCHANGED
        else -> throw SerializationException("unknown file status")
    }

private fun String.toWorkingDiffFileStatus(): CacWorkingDiffFileStatus =
    when (this) {
        "added" -> CacWorkingDiffFileStatus.ADDED
        "deleted" -> CacWorkingDiffFileStatus.DELETED
        "modified" -> CacWorkingDiffFileStatus.MODIFIED
        else -> throw SerializationException("unknown status")
    }

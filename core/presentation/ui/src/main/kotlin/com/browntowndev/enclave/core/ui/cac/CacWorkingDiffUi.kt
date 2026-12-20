package com.browntowndev.enclave.core.ui.cac

import androidx.compose.runtime.Immutable

/** Presentation load state for the pre-PR working-diff view (ENC-1070). */
@Immutable
sealed interface CacWorkingDiffLoadUi {
    data object Loading : CacWorkingDiffLoadUi

    data class Clean(
        val baseSha: String,
    ) : CacWorkingDiffLoadUi

    data class Ready(
        val baseSha: String,
        val truncated: Boolean,
        val files: List<GitHubPrFileUi>,
        val diffs: List<GitHubPrFileDiffUi>,
    ) : CacWorkingDiffLoadUi

    data class Failed(
        val message: String,
    ) : CacWorkingDiffLoadUi
}

@Immutable
data class CacWorkingDiffCopy(
    val title: String,
    val loading: String,
    val clean: String,
    val truncated: String,
    val baseLine: (String) -> String,
    val files: GitHubPrFileListCopy,
    val diffs: GitHubPrDiffCopy,
)

@Immutable
data class CacWorkingDiffActions(
    val onFileSelected: (String) -> Unit = {},
    val onToggleExpanded: (String) -> Unit = {},
)

package com.browntowndev.enclave.core.ui.cac

import androidx.compose.runtime.Immutable

/** Presentation load state for the pre-PR working-diff view (ENC-1070). */
@Immutable
sealed interface CacWorkingDiffLoadUi {
    data object Loading : CacWorkingDiffLoadUi

    data class Clean(
        val baseSha: String,
    ) : CacWorkingDiffLoadUi {
        /** Short (7-char) SHA for the header base line (ENC-1427). */
        val baseShaShort: String get() = baseSha.take(7)
    }

    data class Ready(
        val baseSha: String,
        val truncated: Boolean,
        val rows: List<GitHubPrFileDiffRowUi>,
    ) : CacWorkingDiffLoadUi {
        /** Short (7-char) SHA for the header base line (ENC-1427). */
        val baseShaShort: String get() = baseSha.take(7)

        val additions: Int get() = rows.sumOf { it.additions }

        val deletions: Int get() = rows.sumOf { it.deletions }
    }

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
    /** Formats the short SHA base label, e.g. "Base %1$s" (ENC-1427). */
    val baseLine: (String) -> String,
    /** Muted suffix after the base label, e.g. "· short SHA" (ENC-1427). */
    val shortShaSuffix: String,
    val vsWorkingTree: String,
    val vsWorkingTreeOn: (String) -> String,
    val filesCount: (Int) -> String,
    val diffList: GitHubPrFileDiffListCopy,
)

@Immutable
data class CacWorkingDiffActions(
    val onToggleExpanded: (String) -> Unit = {},
)

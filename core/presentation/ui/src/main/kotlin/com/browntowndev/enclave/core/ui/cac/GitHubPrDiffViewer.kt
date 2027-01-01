package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Per-file expandable diff with added, removed, and context lines (ENC-1068). */
@Composable
fun GitHubPrDiffViewer(
    state: GitHubPrLoadUi<List<GitHubPrFileDiffUi>>,
    copy: GitHubPrDiffCopy,
    actions: GitHubPrDiffActions,
    modifier: Modifier = Modifier,
) {
    GitHubPrLoadPanel(
        state = state.readyOrEmpty(),
        copy =
            GitHubPrLoadCopy(
                title = copy.title,
                loading = copy.loading,
                empty = copy.empty,
            ),
        modifier = modifier,
    ) { files ->
        GitHubPrDiffFiles(files, copy, actions)
    }
}

@Immutable
data class GitHubPrDiffCopy(
    val title: String,
    val loading: String,
    val empty: String,
    val expandAction: String,
    val collapseAction: String,
    val truncated: String,
)

@Immutable
data class GitHubPrDiffActions(
    val onToggleExpanded: (String) -> Unit = {},
)

@Composable
private fun GitHubPrDiffFiles(
    files: List<GitHubPrFileDiffUi>,
    copy: GitHubPrDiffCopy,
    actions: GitHubPrDiffActions,
) {
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    files.forEach { file ->
        GitHubPrDiffFile(file, copy, actions)
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    }
}

@Composable
private fun GitHubPrDiffFile(
    file: GitHubPrFileDiffUi,
    copy: GitHubPrDiffCopy,
    actions: GitHubPrDiffActions,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { actions.onToggleExpanded(file.path) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = file.path,
            modifier = Modifier.weight(1f),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        Text(
            text = if (file.expanded) copy.collapseAction else copy.expandAction,
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            color = EnclaveThemeAccessor.colors.accent,
        )
    }
    if (file.truncated) {
        Text(
            text = copy.truncated,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.error,
        )
    }
    if (file.expanded) {
        file.hunks.forEach { hunk -> GitHubPrDiffHunk(hunk) }
    }
}

@Composable
private fun GitHubPrDiffHunk(hunk: GitHubPrDiffHunkUi) {
    Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Text(
            text = hunk.header,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        hunk.lines.forEach { line -> GitHubPrDiffLine(line) }
    }
}

@Composable
private fun GitHubPrDiffLine(line: GitHubPrDiffLineUi) {
    val (marker, color) =
        when (line.kind) {
            GitHubPrDiffLineKindUi.Added -> "+" to EnclaveThemeAccessor.colors.success
            GitHubPrDiffLineKindUi.Removed -> "-" to EnclaveThemeAccessor.colors.error
            GitHubPrDiffLineKindUi.Context -> " " to EnclaveThemeAccessor.colors.textPrimary
        }
    Text(
        text = "$marker ${line.text}",
        modifier = Modifier.padding(vertical = 1.dp),
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = color,
    )
}

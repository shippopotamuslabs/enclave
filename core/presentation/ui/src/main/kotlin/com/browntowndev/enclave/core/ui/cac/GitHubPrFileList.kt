package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Changed-file list with status and addition/deletion counts (ENC-1068). */
@Composable
fun GitHubPrFileList(
    state: GitHubPrLoadUi<List<GitHubPrFileUi>>,
    copy: GitHubPrFileListCopy,
    actions: GitHubPrFileListActions,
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
        GitHubPrFileRows(files, copy, actions)
    }
}

@Immutable
data class GitHubPrFileListCopy(
    val title: String,
    val loading: String,
    val empty: String,
    val statusLabel: (GitHubPrFileStatusUi) -> String,
    val countsLine: (Int, Int) -> String,
    val renamedLine: (String) -> String,
)

@Immutable
data class GitHubPrFileListActions(
    val onFileSelected: (String) -> Unit = {},
)

@Composable
private fun GitHubPrFileRows(
    files: List<GitHubPrFileUi>,
    copy: GitHubPrFileListCopy,
    actions: GitHubPrFileListActions,
) {
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    files.forEach { file ->
        GitHubPrFileRow(file, copy, actions)
    }
}

@Composable
private fun GitHubPrFileRow(
    file: GitHubPrFileUi,
    copy: GitHubPrFileListCopy,
    actions: GitHubPrFileListActions,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { actions.onFileSelected(file.path) },
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = file.path,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        file.previousPath?.let { previous ->
            Text(
                text = copy.renamedLine(previous),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = copy.statusLabel(file.status),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Text(
                text = copy.countsLine(file.additions, file.deletions),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Pre-PR working-diff screen: clean, truncated, and daemon-error states (ENC-1070). */
@Composable
fun CacWorkingDiffScreen(
    state: CacWorkingDiffLoadUi,
    copy: CacWorkingDiffCopy,
    actions: CacWorkingDiffActions,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            EnclaveBackScreenHeader(title = copy.title, onBackClick = onBackClick)
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(ShippopotamusSpacing.s16),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
        ) {
            when (state) {
                CacWorkingDiffLoadUi.Loading ->
                    WorkingDiffStatusPanel(
                        load = GitHubPrLoadUi.Loading,
                        copy = copy,
                    )
                is CacWorkingDiffLoadUi.Failed ->
                    WorkingDiffStatusPanel(
                        load = GitHubPrLoadUi.Failed(state.message),
                        copy = copy,
                    )
                is CacWorkingDiffLoadUi.Clean ->
                    WorkingDiffStatusPanel(
                        load = GitHubPrLoadUi.Ready(state.baseSha),
                        copy = copy,
                    ) { baseSha ->
                        Text(
                            text = copy.baseLine(baseSha),
                            style = EnclaveThemeAccessor.spec.typography.bodySmall,
                            color = EnclaveThemeAccessor.colors.textMuted,
                        )
                        GitHubPrSurfaceStatus(copy.clean)
                    }
                is CacWorkingDiffLoadUi.Ready ->
                    WorkingDiffReadyContent(state = state, copy = copy, actions = actions)
            }
        }
    }
}

@Composable
private fun WorkingDiffReadyContent(
    state: CacWorkingDiffLoadUi.Ready,
    copy: CacWorkingDiffCopy,
    actions: CacWorkingDiffActions,
) {
    Text(
        text = copy.baseLine(state.baseSha),
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
    if (state.truncated) {
        GitHubPrSurfaceStatus(copy.truncated, error = true)
    }
    GitHubPrFileList(
        state = GitHubPrLoadUi.Ready(state.files),
        copy = copy.files,
        actions = GitHubPrFileListActions(onFileSelected = actions.onFileSelected),
    )
    GitHubPrDiffViewer(
        state = GitHubPrLoadUi.Ready(state.diffs),
        copy = copy.diffs,
        actions = GitHubPrDiffActions(onToggleExpanded = actions.onToggleExpanded),
    )
}

@Composable
private fun WorkingDiffStatusPanel(
    load: GitHubPrLoadUi<String>,
    copy: CacWorkingDiffCopy,
    ready: @Composable (String) -> Unit = {},
) {
    GitHubPrLoadPanel(
        state = load,
        copy =
            GitHubPrLoadCopy(
                title = copy.title,
                loading = copy.loading,
                empty = copy.clean,
            ),
        ready = ready,
    )
}

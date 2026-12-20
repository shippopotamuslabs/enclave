package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Assembled in-app pull-request viewer (ENC-1069). */
@Composable
fun GitHubPrViewerScreen(
    state: GitHubPrViewerLoadUi,
    copy: GitHubPrViewerCopy,
    actions: GitHubPrViewerActions,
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
                GitHubPrViewerLoadUi.Loading ->
                    GitHubPrViewerStatusPanel(GitHubPrLoadUi.Loading, copy)
                GitHubPrViewerLoadUi.Empty ->
                    GitHubPrViewerStatusPanel(GitHubPrLoadUi.Empty, copy)
                is GitHubPrViewerLoadUi.Failed ->
                    GitHubPrViewerStatusPanel(GitHubPrLoadUi.Failed(state.message), copy)
                is GitHubPrViewerLoadUi.Ready -> GitHubPrViewerReady(state, copy, actions)
            }
        }
    }
}

@Composable
private fun GitHubPrViewerStatusPanel(
    load: GitHubPrLoadUi<Unit>,
    copy: GitHubPrViewerCopy,
) {
    GitHubPrLoadPanel(
        state = load,
        title = copy.title,
        loading = copy.loading,
        empty = copy.empty,
    ) {}
}

@Composable
private fun GitHubPrViewerReady(
    state: GitHubPrViewerLoadUi.Ready,
    copy: GitHubPrViewerCopy,
    actions: GitHubPrViewerActions,
) {
    if (state.bodyTruncated) {
        GitHubPrSurfaceStatus(copy.bodyTruncated, error = true)
    }
    if (state.truncated) {
        GitHubPrSurfaceStatus(copy.truncated, error = true)
    }
    GitHubPrHeader(state = GitHubPrLoadUi.Ready(state.header), copy = copy.header)
    GitHubPrChecksSummary(state = GitHubPrLoadUi.Ready(state.checks), copy = copy.checks)
    GitHubPrReviewState(state = GitHubPrLoadUi.Ready(state.review), copy = copy.review)
    GitHubPrMergeButton(
        state = GitHubPrLoadUi.Ready(state.merge),
        copy = copy.merge,
        actions = GitHubPrMergeActions(onMerge = actions.onMerge),
    )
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

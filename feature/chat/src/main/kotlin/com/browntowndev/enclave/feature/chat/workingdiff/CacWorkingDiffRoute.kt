package com.browntowndev.enclave.feature.chat.workingdiff

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffActions
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffCopy
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffLoadUi
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffScreen
import com.browntowndev.enclave.core.ui.cac.GitHubPrDiffCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileListCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileStatusUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacPaywallDialog
import com.browntowndev.enclave.feature.chat.R

/** Hosts the pre-PR working-diff screen for the active chat's CAC session. */
@Composable
fun CacWorkingDiffRoute(
    chatId: String?,
    onNavigateBack: () -> Unit,
    viewModel: CacWorkingDiffViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.signedOut) {
        if (uiState.signedOut) onNavigateBack()
    }
    LaunchedEffect(chatId, uiState.access) {
        if (uiState.access == CacAccessUi.Live) viewModel.load(chatId)
    }
    if (uiState.access == CacAccessUi.Paywall) {
        CacPaywallDialog(onDismiss = onNavigateBack)
        return
    }
    if (uiState.access != CacAccessUi.Live) {
        Scaffold(
            topBar = {
                EnclaveBackScreenHeader(
                    title = stringResource(R.string.cac_working_diff_title),
                    onBackClick = onNavigateBack,
                )
            },
        ) { innerPadding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(ShippopotamusSpacing.s16),
            ) {
                Text(text = stringResource(R.string.workbench_access_loading))
            }
        }
        return
    }
    val copy = workingDiffCopy()
    val screenState =
        when (val state = uiState.screen) {
            CacWorkingDiffScreenState.Loading -> CacWorkingDiffLoadUi.Loading
            is CacWorkingDiffScreenState.Loaded -> state.load
            is CacWorkingDiffScreenState.Failed -> CacWorkingDiffLoadUi.Failed(failureMessage(state.reason))
        }
    CacWorkingDiffScreen(
        state = screenState,
        copy = copy,
        actions =
            CacWorkingDiffActions(
                onToggleExpanded = viewModel::onToggleExpanded,
            ),
        onBackClick = onNavigateBack,
    )
}

@Composable
private fun workingDiffCopy(): CacWorkingDiffCopy {
    val resources = LocalResources.current
    return CacWorkingDiffCopy(
        title = stringResource(R.string.cac_working_diff_title),
        loading = stringResource(R.string.cac_working_diff_loading),
        clean = stringResource(R.string.cac_working_diff_clean),
        truncated = stringResource(R.string.cac_working_diff_truncated),
        baseLine = { sha -> resources.getString(R.string.cac_working_diff_base, sha) },
        files =
            GitHubPrFileListCopy(
                title = stringResource(R.string.cac_working_diff_files),
                loading = stringResource(R.string.cac_working_diff_loading),
                empty = stringResource(R.string.cac_working_diff_clean),
                statusLabel = { status ->
                    resources.getString(
                        when (status) {
                            GitHubPrFileStatusUi.Added -> R.string.cac_working_diff_status_added
                            GitHubPrFileStatusUi.Removed -> R.string.cac_working_diff_status_removed
                            GitHubPrFileStatusUi.Modified -> R.string.cac_working_diff_status_modified
                            GitHubPrFileStatusUi.Renamed -> R.string.cac_working_diff_status_renamed
                            GitHubPrFileStatusUi.Copied -> R.string.cac_working_diff_status_copied
                            GitHubPrFileStatusUi.Changed -> R.string.cac_working_diff_status_changed
                            GitHubPrFileStatusUi.Unchanged -> R.string.cac_working_diff_status_unchanged
                        },
                    )
                },
                countsLine = { additions, deletions ->
                    resources.getString(R.string.cac_working_diff_counts, additions, deletions)
                },
                renamedLine = { previous -> resources.getString(R.string.cac_working_diff_renamed, previous) },
            ),
        diffs =
            GitHubPrDiffCopy(
                title = stringResource(R.string.cac_working_diff_diff),
                loading = stringResource(R.string.cac_working_diff_loading),
                empty = stringResource(R.string.cac_working_diff_clean),
                expandAction = stringResource(R.string.cac_working_diff_expand),
                collapseAction = stringResource(R.string.cac_working_diff_collapse),
                truncated = stringResource(R.string.cac_working_diff_file_truncated),
            ),
    )
}

@Composable
private fun failureMessage(reason: CacWorkingDiffFailureUi): String =
    when (reason) {
        CacWorkingDiffFailureUi.MissingChat -> stringResource(R.string.cac_working_diff_error_missing_chat)
        CacWorkingDiffFailureUi.UnknownSession -> stringResource(R.string.cac_working_diff_error_unknown_session)
        CacWorkingDiffFailureUi.WorkspaceUnavailable -> stringResource(R.string.cac_working_diff_error_workspace)
        CacWorkingDiffFailureUi.NoGitBaseline -> stringResource(R.string.cac_working_diff_error_baseline)
        CacWorkingDiffFailureUi.DaemonError -> stringResource(R.string.cac_working_diff_error_daemon)
    }

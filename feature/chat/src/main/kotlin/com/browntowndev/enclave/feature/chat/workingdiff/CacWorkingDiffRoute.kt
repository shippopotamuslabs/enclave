package com.browntowndev.enclave.feature.chat.workingdiff

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffActions
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffCopy
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffLoadUi
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffScreen
import com.browntowndev.enclave.feature.chat.CacAccessGate
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.githubpr.gitHubPrFileDiffListCopy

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
    CacAccessGate(
        access = uiState.access,
        title = stringResource(R.string.cac_working_diff_title),
        onBack = onNavigateBack,
    ) {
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
            environment = uiState.environment,
        )
    }
}

@Composable
private fun workingDiffCopy(): CacWorkingDiffCopy {
    val resources = LocalResources.current
    return CacWorkingDiffCopy(
        title = stringResource(R.string.cac_working_diff_title),
        loading = stringResource(R.string.cac_working_diff_loading),
        clean = stringResource(R.string.cac_working_diff_clean),
        truncated = stringResource(R.string.cac_working_diff_truncated),
        baseLine = { shortSha -> resources.getString(R.string.cac_working_diff_base_short, shortSha) },
        shortShaSuffix = stringResource(R.string.cac_working_diff_short_suffix),
        vsWorkingTree = stringResource(R.string.cac_working_diff_vs_tree),
        vsWorkingTreeOn = { environment ->
            resources.getString(R.string.cac_working_diff_vs_tree_on, environment)
        },
        filesCount = { count -> resources.getString(R.string.cac_working_diff_files_count, count) },
        diffList = gitHubPrFileDiffListCopy(stringResource(R.string.cac_working_diff_clean)),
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

package com.browntowndev.enclave.feature.chat.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.feature.chat.CacChooserDrillDownActions
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState

/**
 * CAC remote-session chooser sheet (ENC-384). The session dock itself lives
 * in [CacSessionBanner] (CacSessionDock.kt); this file owns only the
 * chooser sheet and its resume refresh.
 */

/** Runs [onResume] on ON_RESUME, skipping the attach-time dispatch when already resumed (mirrors settings' RefreshOnResume). */
@Composable
private fun RefreshChooserOnResume(onResume: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, onResume) {
        var resumedAtAttach = lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (resumedAtAttach) resumedAtAttach = false else onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

// ENC-1437 (LongParameterList, kept): chooser bottom-sheet hoisting surface forwarded to CacSessionChooserContent; grouping would scatter the distinct environment/repo-picker steps.
@Suppress("LongParameterList")
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CacSessionChooserBottomSheet(
    chooser: CacSessionChooserUiState,
    onEnvironmentSelected: (String) -> Unit,
    onStartClick: () -> Unit,
    onDismiss: () -> Unit,
    repoPickerActions: GitHubRepoPickerActions = GitHubRepoPickerActions(),
    onSearchQueryChange: (String) -> Unit = {},
    onFromGitHubClick: () -> Unit = {},
    onRepoPickerBack: () -> Unit = {},
    onRepoPickerContinueClick: () -> Unit = {},
    onManualEnvironmentClick: () -> Unit = {},
    onChooserResume: () -> Unit = {},
    onRetryEnvironmentsLoad: () -> Unit = {},
    drillDownActions: CacChooserDrillDownActions = CacChooserDrillDownActions(),
) {
    // Returning from the GitHub connect browser flow resumes the sheet:
    // silently refresh the picker so Disconnected flips to Ready (ENC-1130).
    RefreshChooserOnResume(onChooserResume)
    EnclaveModalBottomSheet(onDismissRequest = onDismiss) {
        CacSessionChooserContent(
            chooser = chooser,
            onEnvironmentSelected = onEnvironmentSelected,
            onStartClick = onStartClick,
            repoPickerActions = repoPickerActions,
            onSearchQueryChange = onSearchQueryChange,
            onFromGitHubClick = onFromGitHubClick,
            onRepoPickerBack = onRepoPickerBack,
            onRepoPickerContinueClick = onRepoPickerContinueClick,
            onManualEnvironmentClick = onManualEnvironmentClick,
            onRetryEnvironmentsLoad = onRetryEnvironmentsLoad,
            drillDownActions = drillDownActions,
        )
    }
}

package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Pre-PR working-diff screen: clean, truncated, and daemon-error states (ENC-1070). */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun CacWorkingDiffScreen(
    state: CacWorkingDiffLoadUi,
    copy: CacWorkingDiffCopy,
    actions: CacWorkingDiffActions,
    onBackClick: () -> Unit,
    environment: String? = null,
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
                        load = GitHubPrLoadUi.Ready(state.baseShaShort),
                        copy = copy,
                    ) { shortSha ->
                        Text(
                            text = copy.baseLine(shortSha),
                            style = EnclaveThemeAccessor.spec.typography.bodySmall,
                            color = EnclaveThemeAccessor.colors.textMuted,
                        )
                        GitHubPrSurfaceStatus(copy.clean)
                    }
                is CacWorkingDiffLoadUi.Ready ->
                    WorkingDiffReadyContent(
                        state = state,
                        copy = copy,
                        actions = actions,
                        environment = environment,
                    )
            }
        }
    }
}

@Composable
private fun WorkingDiffReadyContent(
    state: CacWorkingDiffLoadUi.Ready,
    copy: CacWorkingDiffCopy,
    actions: CacWorkingDiffActions,
    environment: String?,
) {
    WorkingDiffHeader(state = state, copy = copy, environment = environment)
    if (state.truncated) {
        GitHubPrSurfaceStatus(copy.truncated, error = true)
    }
    GitHubPrFileDiffList(
        state = GitHubPrLoadUi.Ready(state.rows),
        copy = copy.diffList,
        actions = GitHubPrFileDiffListActions(onToggleExpanded = actions.onToggleExpanded),
    )
}

@Composable
private fun WorkingDiffHeader(
    state: CacWorkingDiffLoadUi.Ready,
    copy: CacWorkingDiffCopy,
    environment: String?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text =
                    buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = EnclaveThemeAccessor.colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        ) {
                            append(copy.baseLine(state.baseShaShort))
                        }
                        append(" ")
                        withStyle(SpanStyle(color = EnclaveThemeAccessor.colors.textMuted)) {
                            append(copy.shortShaSuffix)
                        }
                    },
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            )
            Text(
                text =
                    environment?.takeIf { it.isNotBlank() }?.let { copy.vsWorkingTreeOn(it) }
                        ?: copy.vsWorkingTree,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = copy.filesCount(state.rows.size),
                style =
                    EnclaveThemeAccessor.spec.typography.bodyLarge
                        .copy(fontWeight = FontWeight.SemiBold),
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Text(
                text =
                    diffCountsText(
                        additions = state.additions,
                        deletions = state.deletions,
                        additionsColor = EnclaveThemeAccessor.colors.success,
                        deletionsColor = EnclaveThemeAccessor.colors.error,
                    ),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            )
        }
    }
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

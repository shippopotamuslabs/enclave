package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPicker
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerCopy
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerSection
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.R

internal data class ChooserRepoPickerStepArgs(
    val chooser: CacSessionChooserUiState,
    val pickerStep: CacChooserStepUi.RepoPicker,
    val repoPickerActions: GitHubRepoPickerActions,
    val onSearchQueryChange: (String) -> Unit,
    val onRepoPickerBack: () -> Unit,
    val onRepoPickerContinueClick: () -> Unit,
)

@Composable
internal fun ChooserRepoPickerStep(
    chooserRepoPickerStepArgs: ChooserRepoPickerStepArgs,
) {
    ChooserRepoPickerHeader(onRepoPickerBack = chooserRepoPickerStepArgs.onRepoPickerBack)

    EnclaveSearchField(
        value = chooserRepoPickerStepArgs.pickerStep.searchQuery,
        onValueChange = chooserRepoPickerStepArgs.onSearchQueryChange,
        placeholder = stringResource(R.string.cac_chooser_search_repos),
    )

    when (val picker = chooserRepoPickerStepArgs.chooser.repoPicker) {
        is GitHubRepoPickerUiState.Disconnected ->
            CacChooserConnectView(message = picker.message, onConnect = chooserRepoPickerStepArgs.repoPickerActions.onConnect)
        GitHubRepoPickerUiState.Hidden ->
            Text(
                text = stringResource(R.string.cac_chooser_picker_unavailable),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        else ->
            ChooserRepoPickerReady(
                chooser = chooserRepoPickerStepArgs.chooser,
                pickerStep = chooserRepoPickerStepArgs.pickerStep,
                picker = picker,
                repoPickerActions = chooserRepoPickerStepArgs.repoPickerActions,
                onRepoPickerContinueClick = chooserRepoPickerStepArgs.onRepoPickerContinueClick,
            )
    }
}

@Composable
internal fun ChooserRepoPickerHeader(onRepoPickerBack: () -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onRepoPickerBack),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.cac_chooser_from_github),
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
    }
}

@Composable
internal fun ChooserRepoPickerReady(
    chooser: CacSessionChooserUiState,
    pickerStep: CacChooserStepUi.RepoPicker,
    picker: GitHubRepoPickerUiState,
    repoPickerActions: GitHubRepoPickerActions,
    onRepoPickerContinueClick: () -> Unit,
) {
    val ready = picker as? GitHubRepoPickerUiState.Ready
    val sections = ready?.let { chooserPickerSections(chooser, pickerStep, it.repositories) }
    val picked = ready != null && chooser.project.isNotBlank() && chooser.project in ready.repositories
    val isBinding = pickerStep.binding == CacChooserStepUi.RepoPicker.BindState.Binding
    GitHubRepoPicker(
        state = picker,
        selectedRepository = chooser.project,
        actions = repoPickerActions,
        copy = chatRepoPickerCopy(),
        sections = sections,
        radioSelection = true,
        grouped = true,
        leadingIcon = {
            Icon(
                painter = painterResource(R.drawable.ic_github_mark),
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.size(24.dp),
            )
        },
        footer =
            if (ready == null) {
                null
            } else {
                {
                    ChooserRepoPickerFooter(
                        chooserRepoPickerFooterArgs = ChooserRepoPickerFooterArgs(
                            chooser = chooser,
                            pickerStep = pickerStep,
                            sections = sections.orEmpty(),
                            picked = picked,
                            isBinding = isBinding,
                            onContinueClick = onRepoPickerContinueClick,
                        ),
                    )
                }
            },
    )
}

@Composable
internal fun chooserPickerSections(
    chooser: CacSessionChooserUiState,
    pickerStep: CacChooserStepUi.RepoPicker,
    repositories: List<String>,
): List<GitHubRepoPickerSection> {
    val recentHeader = stringResource(R.string.cac_chooser_recent_repos)
    val allHeader = stringResource(R.string.cac_chooser_all_repos)
    val boundSlugs = chooser.environments.mapTo(hashSetOf()) { it.repoSlug }.filter { it.isNotBlank() }.toSet()
    val query = pickerStep.searchQuery.trim()
    fun matches(repo: String) = query.isEmpty() || repo.contains(query, ignoreCase = true)
    val recent = repositories.filter { it in boundSlugs && matches(it) }
    val all = repositories.filter { it !in boundSlugs && matches(it) }
    return buildList {
        if (recent.isNotEmpty()) add(GitHubRepoPickerSection(header = recentHeader, repositories = recent))
        if (all.isNotEmpty()) add(GitHubRepoPickerSection(header = allHeader, repositories = all))
    }
}

internal data class ChooserRepoPickerFooterArgs(
    val chooser: CacSessionChooserUiState,
    val pickerStep: CacChooserStepUi.RepoPicker,
    val sections: List<GitHubRepoPickerSection>,
    val picked: Boolean,
    val isBinding: Boolean,
    val onContinueClick: () -> Unit,
)

@Composable
internal fun ChooserRepoPickerFooter(
    chooserRepoPickerFooterArgs: ChooserRepoPickerFooterArgs,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChooserRepoPickerFooterMessages(
            chooser = chooserRepoPickerFooterArgs.chooser,
            pickerStep = chooserRepoPickerFooterArgs.pickerStep,
            sections = chooserRepoPickerFooterArgs.sections,
            picked = chooserRepoPickerFooterArgs.picked,
        )
        EnclavePrimaryButton(
            text =
                stringResource(if (chooserRepoPickerFooterArgs.isBinding) R.string.cac_chooser_binding else R.string.cac_chooser_continue),
            onClick = chooserRepoPickerFooterArgs.onContinueClick,
            enabled = chooserRepoPickerFooterArgs.picked && !chooserRepoPickerFooterArgs.isBinding,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun ChooserRepoPickerFooterMessages(
    chooser: CacSessionChooserUiState,
    pickerStep: CacChooserStepUi.RepoPicker,
    sections: List<GitHubRepoPickerSection>,
    picked: Boolean,
) {
    if (pickerStep.searchQuery.isNotBlank() && sections.all { it.repositories.isEmpty() }) {
        Text(
            text = stringResource(R.string.cac_chooser_no_repo_results),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
    if (pickerStep.binding == CacChooserStepUi.RepoPicker.BindState.Failed) {
        Text(
            text = stringResource(R.string.cac_chooser_bind_failed),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.error,
        )
    }
    if (!picked) {
        Text(
            text =
                if (chooser.selectedEnvironment.isNotBlank()) {
                    stringResource(R.string.cac_chooser_picker_hint_env, chooser.selectedEnvironment)
                } else {
                    stringResource(R.string.cac_chooser_picker_hint)
                },
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

/**
 * In-place GitHub connect view for the chooser's repo section (ENC-1130):
 * shown instead of the shared picker while Disconnected. [message] carries
 * the last connect failure and stays visible above the button until the
 * picker reloads on resume.
 */
@Composable
internal fun CacChooserConnectView(
    message: String?,
    onConnect: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_github_mark),
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = stringResource(R.string.cac_chooser_connect_body),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (!message.isNullOrBlank()) {
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.error,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        EnclavePrimaryButton(
            text = stringResource(R.string.cac_chooser_repo_connect_action),
            onClick = onConnect,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun chatRepoPickerCopy(): GitHubRepoPickerCopy =
    GitHubRepoPickerCopy(
        loading = stringResource(R.string.cac_chooser_repo_loading),
        failed = stringResource(R.string.cac_chooser_repo_failed),
        connectPrompt = stringResource(R.string.cac_chooser_repo_connect),
        connectAction = stringResource(R.string.cac_chooser_repo_connect_action),
        empty = stringResource(R.string.cac_chooser_repo_empty),
        manageApp = stringResource(R.string.cac_chooser_repo_manage),
        retry = stringResource(R.string.cac_chooser_repo_retry),
        choosePrompt = stringResource(R.string.cac_chooser_repo_choose),
        showLoadingSpinner = true,
    )

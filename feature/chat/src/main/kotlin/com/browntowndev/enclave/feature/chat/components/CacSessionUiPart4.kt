package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserCheck
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserIconSlot
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.workbench.environmentVersionCheckpointSegments
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCard
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerSection
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerCopy
import com.browntowndev.enclave.feature.chat.R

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
internal fun ChooserSectionHeader(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = EnclaveThemeAccessor.colors.textPrimary,
    )
}

@Composable
internal fun ChooserEnvironmentRow(
    environment: WorkbenchEnvironmentRowUi,
    selected: Boolean,
    statusText: String,
    onClick: () -> Unit,
    isJustAdded: Boolean = false,
) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val details =
        buildList {
            if (environment.repoSlug.isNotBlank()) add(environment.repoSlug)
            addAll(resources.environmentVersionCheckpointSegments(environment.version, environment.checkpointRef))
        }
    EnclaveChooserRow(
        title = environment.name,
        subtitle = details.joinToString(" · ").ifBlank { null },
        leading = {
            EnclaveChooserIconSlot {
                Icon(
                    imageVector = Icons.Filled.Terminal,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.textPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (environment.status != CacEnvironmentReviewStatusUi.Unknown) {
                    Text(
                        text = statusText,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                if (selected) EnclaveChooserCheck()
            }
        },
        titleTrailing = {
            if (isJustAdded) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.cac_chooser_just_added),
                    style = EnclaveThemeAccessor.spec.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
            }
        },
        onClick = onClick,
    )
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

/**
 * In-chat approval prompt (ENC-814): surfaces above the input bar when a
 * completed CAC session left an environment pending approval. The button
 * deep-links to the workbench review screen; approval happens there.
 */
@Composable
fun CacEnvironmentApprovalPrompt(
    prompt: CacEnvironmentApprovalPromptUiState,
    onGoToApproval: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    CacEnvironmentApprovalPromptCard(
        state = prompt,
        copy =
            CacEnvironmentApprovalPromptCopy(
                title = stringResource(R.string.workbench_prompt_title),
                body = { name, repo -> resources.getString(R.string.workbench_prompt_body, name, repo) },
                goToApprovalAction = stringResource(R.string.workbench_prompt_action),
            ),
        actions = CacEnvironmentApprovalPromptActions(onGoToApproval = onGoToApproval),
        modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

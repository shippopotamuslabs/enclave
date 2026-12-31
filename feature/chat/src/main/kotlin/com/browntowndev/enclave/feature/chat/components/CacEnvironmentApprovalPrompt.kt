package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCard
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.feature.chat.R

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

package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCard
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewCard
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewUiState
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupForm
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormUiState
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActions
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActionsCard
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActionsCopy
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActionsUiState
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Screenshot goldens for the ENC-814 workbench components: setup entry card,
 * manual setup form, review/approve surface, and the in-chat approval prompt
 * across Tonal / NeoBrutalist x Light / Dark. The component files carry no
 * production previews (ENC-1049 pattern).
 */
@Composable
private fun WorkbenchActionsSample(state: CacWorkbenchActionsUiState = CacWorkbenchActionsUiState()) {
    CacWorkbenchActionsCard(
        state = state,
        copy =
            CacWorkbenchActionsCopy(
                title = "Set up environment",
                noRepositoryBody = "Pick a repository first. Then choose how to set up its environment.",
                repositoryBody = { repo -> "Repository: $repo" },
                setupWithAgentAction = "Set up with agent",
                manualConfigureAction = "Manually configure",
            ),
        actions = CacWorkbenchActions(),
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
    )
}

@Composable
private fun SetupFormSample(state: CacEnvironmentSetupFormUiState = CacEnvironmentSetupFormUiState()) {
    CacEnvironmentSetupForm(
        state = state,
        copy =
            CacEnvironmentSetupFormCopy(
                title = "Configure environment",
                nameLabel = "Environment name",
                setupScriptLabel = "Setup script",
                setupScriptPlaceholder = "Paste your setup script",
                computeLabel = "Compute size",
                computeOptionLabel = { option ->
                    when (option) {
                        CacComputeOptionUi.Small -> "Small"
                        CacComputeOptionUi.Medium -> "Medium"
                        CacComputeOptionUi.Large -> "Large"
                        CacComputeOptionUi.Custom -> "Custom"
                    }
                },
                customVcpuLabel = "vCPU",
                customRamLabel = "RAM (GB)",
                saveAction = "Save environment",
                errorText = { error ->
                    when (error) {
                        CacEnvironmentFormErrorUi.BlankName -> "Enter an environment name."
                        CacEnvironmentFormErrorUi.InvalidRepository -> "Pick a repository from your connected repositories."
                        CacEnvironmentFormErrorUi.BlankSetupScript -> "Enter a setup script."
                        CacEnvironmentFormErrorUi.InvalidCustomCompute -> "Enter a vCPU count and RAM amount above zero."
                    }
                },
            ),
        actions = CacEnvironmentSetupFormActions(),
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
    )
}

@Composable
private fun ReviewSample(
    state: CacEnvironmentReviewUiState =
        CacEnvironmentReviewUiState(
            name = "enclave-dev",
            repoSlug = "shippopotamuslabs/enclave",
            computeLabel = "Medium",
            computeDetail = "4 vCPU, 8 GB RAM",
            setupScript = "./scripts/setup.sh",
            scriptHash = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
            status = CacEnvironmentReviewStatusUi.PendingApproval,
        ),
) {
    CacEnvironmentReviewCard(
        state = state,
        copy =
            CacEnvironmentReviewCopy(
                title = "Review environment",
                nameLabel = "Name",
                repositoryLabel = "Repository",
                computeLabel = "Compute",
                setupScriptLabel = "Setup script",
                scriptHashLabel = "Script hash (SHA-256)",
                statusLabel = "Status",
                approveAction = "Approve",
                approvedAction = "Approved",
                publishAction = "Publish",
                retryPublishAction = "Retry publish",
                publishingAction = "Publishing…",
                publishedAction = "Published",
                submitDraftAction = "Submit draft",
                revisionLabel = "Revision",
                versionLabel = "Version",
                checkpointLabel = "Checkpoint",
                publishErrorLabel = "Publish error",
                statusText = { status ->
                    when (status) {
                        CacEnvironmentReviewStatusUi.Draft -> "Draft"
                        CacEnvironmentReviewStatusUi.PendingApproval -> "Pending approval"
                        CacEnvironmentReviewStatusUi.Approved -> "Approved"
                        CacEnvironmentReviewStatusUi.Publishing -> "Publishing"
                        CacEnvironmentReviewStatusUi.Published -> "Published"
                        CacEnvironmentReviewStatusUi.Unknown -> "Unknown"
                    }
                },
            ),
        actions = CacEnvironmentReviewActions(),
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
    )
}

@Composable
private fun ApprovalPromptSample() {
    CacEnvironmentApprovalPromptCard(
        state =
            CacEnvironmentApprovalPromptUiState(
                environmentName = "enclave-dev",
                repoSlug = "shippopotamuslabs/enclave",
            ),
        copy =
            CacEnvironmentApprovalPromptCopy(
                title = "Environment ready for approval",
                body = { name, repo -> "I configured $name for $repo. Review it in the workbench and approve it there." },
                goToApprovalAction = "Go to approval",
            ),
        actions = CacEnvironmentApprovalPromptActions(),
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
    )
}

@PreviewTest
@Preview(name = "Tonal Light - Actions With Repo", showBackground = true)
@Composable
fun CacWorkbenchActionsWithRepoTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        WorkbenchActionsSample(CacWorkbenchActionsUiState(selectedRepository = "shippopotamuslabs/enclave"))
    }
}

@PreviewTest
@Preview(name = "Neo Dark - Actions No Repo", showBackground = true, backgroundColor = 0xFF141118)
@Composable
fun CacWorkbenchActionsNoRepoNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkbenchActionsSample()
    }
}

@PreviewTest
@Preview(name = "Tonal Light - Form Empty", showBackground = true)
@Composable
fun CacSetupFormEmptyTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SetupFormSample()
    }
}

@PreviewTest
@Preview(name = "Neo Light - Form Medium Filled", showBackground = true)
@Composable
fun CacSetupFormMediumNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SetupFormSample(
            CacEnvironmentSetupFormUiState(
                name = "enclave-dev",
                setupScript = "./scripts/setup.sh",
                computeOption = CacComputeOptionUi.Medium,
            ),
        )
    }
}

@PreviewTest
@Preview(name = "Tonal Dark - Form Custom Errors", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
fun CacSetupFormCustomErrorsTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SetupFormSample(
            CacEnvironmentSetupFormUiState(
                computeOption = CacComputeOptionUi.Custom,
                errors =
                    listOf(
                        CacEnvironmentFormErrorUi.BlankName,
                        CacEnvironmentFormErrorUi.BlankSetupScript,
                        CacEnvironmentFormErrorUi.InvalidCustomCompute,
                    ),
            ),
        )
    }
}

@PreviewTest
@Preview(name = "Tonal Light - Review Pending", showBackground = true)
@Composable
fun CacReviewPendingTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ReviewSample()
    }
}

@PreviewTest
@Preview(name = "Neo Dark - Review Pending", showBackground = true, backgroundColor = 0xFF141118)
@Composable
fun CacReviewPendingNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ReviewSample()
    }
}

@PreviewTest
@Preview(name = "Neo Light - Review Approved", showBackground = true)
@Composable
fun CacReviewApprovedNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ReviewSample(
            CacEnvironmentReviewUiState(
                name = "enclave-dev",
                repoSlug = "shippopotamuslabs/enclave",
                computeLabel = "Medium",
                computeDetail = "4 vCPU, 8 GB RAM",
                setupScript = "./scripts/setup.sh",
                scriptHash = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
                status = CacEnvironmentReviewStatusUi.Approved,
            ),
        )
    }
}

@PreviewTest
@Preview(name = "Tonal Dark - Approval Prompt", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
fun CacApprovalPromptTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ApprovalPromptSample()
    }
}

@PreviewTest
@Preview(name = "Tonal Dark - Actions With Repo", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
fun CacWorkbenchActionsWithRepoTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        WorkbenchActionsSample(CacWorkbenchActionsUiState(selectedRepository = "shippopotamuslabs/enclave"))
    }
}

@PreviewTest
@Preview(name = "Neo Light - Actions No Repo", showBackground = true)
@Composable
fun CacWorkbenchActionsNoRepoNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkbenchActionsSample()
    }
}

@PreviewTest
@Preview(name = "Neo Dark - Form Empty", showBackground = true, backgroundColor = 0xFF141118)
@Composable
fun CacSetupFormEmptyNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SetupFormSample()
    }
}

@PreviewTest
@Preview(name = "Tonal Dark - Review Pending", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
fun CacReviewPendingTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ReviewSample()
    }
}

@PreviewTest
@Preview(name = "Tonal Light - Approval Prompt", showBackground = true)
@Composable
fun CacApprovalPromptTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ApprovalPromptSample()
    }
}

@PreviewTest
@Preview(name = "Neo Light - Approval Prompt", showBackground = true)
@Composable
fun CacApprovalPromptNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ApprovalPromptSample()
    }
}

@PreviewTest
@Preview(name = "Neo Dark - Approval Prompt", showBackground = true, backgroundColor = 0xFF141118)
@Composable
fun CacApprovalPromptNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ApprovalPromptSample()
    }
}

package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchEnvironmentListUiState
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchMessageUi
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchReviewUi
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchScreen
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchStepUi
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchUiState

/**
 * ENC-814 Slice 2 goldens for the workbench screens and the in-chat
 * approval prompt. Every step renders the production [WorkbenchScreen]
 * inside `EnclaveGlassHost`, matching the workbench NavGraph wiring
 * (Tonal glazes the header over the host; Neo stays opaque), across
 * Tonal Light + Dark. The prompt renders inside the
 * hosted production `ChatScreen` sample, above the input bar, as it
 * appears when a finished agent session leaves an environment pending
 * approval.
 */
@Composable
private fun WorkbenchScreenSample(state: WorkbenchUiState) {
    Box(modifier = Modifier.width(360.dp).height(640.dp)) {
        EnclaveGlassHost {
            WorkbenchScreen(
                uiState = state,
                onNavigateBack = {},
                repoPickerActions = GitHubRepoPickerActions(),
                onSetupWithAgent = {},
                onManualConfigure = {},
                formActions = CacEnvironmentSetupFormActions(),
                onApprove = {},
                onPublish = {},
                onSubmitLocalDraft = {},
                onEnvironmentSelected = {},
            )
        }
    }
}

private fun setupReadyState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.Setup(
                repoPicker =
                    GitHubRepoPickerUiState.Ready(
                        listOf(
                            "shippopotamuslabs/enclave",
                            "shippopotamuslabs/stratum",
                            "shippopotamuslabs/bloviate",
                        ),
                    ),
                selectedRepository = "shippopotamuslabs/enclave",
            ),
    )

private fun setupDisconnectedState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.Setup(
                repoPicker = GitHubRepoPickerUiState.Disconnected(),
                selectedRepository = null,
            ),
    )

private fun manualFormPresetState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.ManualForm(
                selectedRepository = "shippopotamuslabs/enclave",
                form =
                    CacEnvironmentSetupFormUiState(
                        name = "enclave-dev",
                        setupScript = "./scripts/setup.sh",
                        computeOption = CacComputeOptionUi.Medium,
                    ),
            ),
    )

private fun manualFormCustomErrorState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.ManualForm(
                selectedRepository = "shippopotamuslabs/enclave",
                form =
                    CacEnvironmentSetupFormUiState(
                        name = "enclave-dev",
                        setupScript = "./scripts/setup.sh",
                        computeOption = CacComputeOptionUi.Custom,
                        errors = listOf(CacEnvironmentFormErrorUi.InvalidCustomCompute),
                    ),
            ),
    )

private fun reviewSample(): WorkbenchReviewUi =
    WorkbenchReviewUi(
        name = "enclave-dev",
        repoSlug = "shippopotamuslabs/enclave",
        computeOption = CacComputeOptionUi.Medium,
        vcpu = 4,
        ramGb = 8,
        setupScript = "./scripts/setup.sh",
        scriptHash = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
        status = CacEnvironmentReviewStatusUi.PendingApproval,
    )

private fun reviewPendingState(): WorkbenchUiState =
    WorkbenchUiState(step = WorkbenchStepUi.Review(review = reviewSample()))

private fun reviewRevisionChangedState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.Review(
                review = reviewSample(),
                message = WorkbenchMessageUi.RevisionChanged,
            ),
    )

private fun reviewFailedState(): WorkbenchUiState =
    WorkbenchUiState(
        step = WorkbenchStepUi.ReviewFailed(message = WorkbenchMessageUi.ReviewLoadFailed),
    )

private fun setupWithEnvironmentRowsState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.Setup(
                repoPicker =
                    GitHubRepoPickerUiState.Ready(
                        listOf(
                            "shippopotamuslabs/enclave",
                            "shippopotamuslabs/stratum",
                            "shippopotamuslabs/bloviate",
                        ),
                    ),
                selectedRepository = "shippopotamuslabs/enclave",
                environments =
                    WorkbenchEnvironmentListUiState.Ready(
                        rows =
                            listOf(
                                WorkbenchEnvironmentRowUi(
                                    name = "enclave-dev",
                                    repoSlug = "shippopotamuslabs/enclave",
                                    status = CacEnvironmentReviewStatusUi.Published,
                                    version = 2,
                                    checkpointRef = "checkpoint-1",
                                ),
                                WorkbenchEnvironmentRowUi(
                                    name = "stratum-dev",
                                    repoSlug = "shippopotamuslabs/stratum",
                                    status = CacEnvironmentReviewStatusUi.Approved,
                                    version = 1,
                                    publishError = "Daemon blew up",
                                ),
                                WorkbenchEnvironmentRowUi(
                                    name = "local-env",
                                    repoSlug = "shippopotamuslabs/bloviate",
                                    status = CacEnvironmentReviewStatusUi.Draft,
                                    isLocalDraft = true,
                                ),
                            ),
                    ),
            ),
    )

private fun reviewApprovedState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.Review(
                review =
                    reviewSample().copy(
                        status = CacEnvironmentReviewStatusUi.Approved,
                        scriptRevision = 3,
                        version = 2,
                    ),
            ),
    )

private fun reviewPublishingState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.Review(
                review =
                    reviewSample().copy(
                        status = CacEnvironmentReviewStatusUi.Publishing,
                        scriptRevision = 3,
                        version = 2,
                        isPublishing = true,
                    ),
            ),
    )

private fun reviewPublishedState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.Review(
                review =
                    reviewSample().copy(
                        status = CacEnvironmentReviewStatusUi.Published,
                        scriptRevision = 3,
                        version = 2,
                        checkpointRef = "checkpoint-1",
                    ),
            ),
    )

private fun reviewLocalDraftState(): WorkbenchUiState =
    WorkbenchUiState(
        step =
            WorkbenchStepUi.Review(
                review =
                    WorkbenchReviewUi(
                        name = "local-env",
                        repoSlug = "shippopotamuslabs/enclave",
                        computeOption = CacComputeOptionUi.Medium,
                        vcpu = 4,
                        ramGb = 8,
                        setupScript = "./scripts/setup.sh",
                        scriptHash = "",
                        status = CacEnvironmentReviewStatusUi.Draft,
                    ),
            ),
    )

@Composable
private fun ChatApprovalPromptSample() {
    ChatScreenSample(
        uiState =
            chatScreenSampleState(
                isReadOnly = false,
                secondMessageText = "Set up the enclave environment",
            ).copy(
                cacSession =
                    CacSessionUiState(
                        access = CacAccessUi.Live,
                        pendingEnvironmentApproval =
                            CacEnvironmentApprovalPromptUiState(
                                environmentName = "enclave-dev",
                                repoSlug = "shippopotamuslabs/enclave",
                            ),
                    ),
            ),
        useHost = true,
    )
}

@PreviewTest
@Preview(name = "WorkbenchSetupReady Tonal Light", showBackground = true)
@Composable
fun WorkbenchSetupReadyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(setupReadyState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchSetupReady Tonal Dark", showBackground = true)
@Composable
fun WorkbenchSetupReadyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(setupReadyState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchSetupDisconnected Tonal Light", showBackground = true)
@Composable
fun WorkbenchSetupDisconnectedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(setupDisconnectedState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchSetupDisconnected Tonal Dark", showBackground = true)
@Composable
fun WorkbenchSetupDisconnectedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(setupDisconnectedState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchManualFormPreset Tonal Light", showBackground = true)
@Composable
fun WorkbenchManualFormPresetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(manualFormPresetState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchManualFormPreset Tonal Dark", showBackground = true)
@Composable
fun WorkbenchManualFormPresetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(manualFormPresetState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchManualFormCustomError Tonal Light", showBackground = true)
@Composable
fun WorkbenchManualFormCustomErrorTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(manualFormCustomErrorState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchManualFormCustomError Tonal Dark", showBackground = true)
@Composable
fun WorkbenchManualFormCustomErrorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(manualFormCustomErrorState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewPending Tonal Light", showBackground = true)
@Composable
fun WorkbenchReviewPendingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(reviewPendingState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewPending Tonal Dark", showBackground = true)
@Composable
fun WorkbenchReviewPendingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(reviewPendingState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewChanged Tonal Light", showBackground = true)
@Composable
fun WorkbenchReviewChangedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(reviewRevisionChangedState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewChanged Tonal Dark", showBackground = true)
@Composable
fun WorkbenchReviewChangedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(reviewRevisionChangedState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewFailed Tonal Light", showBackground = true)
@Composable
fun WorkbenchReviewFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(reviewFailedState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewFailed Tonal Dark", showBackground = true)
@Composable
fun WorkbenchReviewFailedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(reviewFailedState())
    }
}

@PreviewTest
@Preview(name = "ChatApprovalPrompt Tonal Light", showBackground = true)
@Composable
fun ChatApprovalPromptTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatApprovalPromptSample()
    }
}

@PreviewTest
@Preview(name = "ChatApprovalPrompt Tonal Dark", showBackground = true)
@Composable
fun ChatApprovalPromptTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatApprovalPromptSample()
    }
}

@PreviewTest
@Preview(name = "WorkbenchSetupWithEnvironmentRows Tonal Light", showBackground = true)
@Composable
fun WorkbenchSetupWithEnvironmentRowsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(setupWithEnvironmentRowsState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchSetupWithEnvironmentRows Tonal Dark", showBackground = true)
@Composable
fun WorkbenchSetupWithEnvironmentRowsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(setupWithEnvironmentRowsState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewApproved Tonal Light", showBackground = true)
@Composable
fun WorkbenchReviewApprovedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(reviewApprovedState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewApproved Tonal Dark", showBackground = true)
@Composable
fun WorkbenchReviewApprovedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(reviewApprovedState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewPublishing Tonal Light", showBackground = true)
@Composable
fun WorkbenchReviewPublishingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(reviewPublishingState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewPublishing Tonal Dark", showBackground = true)
@Composable
fun WorkbenchReviewPublishingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(reviewPublishingState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewPublished Tonal Light", showBackground = true)
@Composable
fun WorkbenchReviewPublishedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(reviewPublishedState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewPublished Tonal Dark", showBackground = true)
@Composable
fun WorkbenchReviewPublishedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(reviewPublishedState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewLocalDraft Tonal Light", showBackground = true)
@Composable
fun WorkbenchReviewLocalDraftTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WorkbenchScreenSample(reviewLocalDraftState())
    }
}

@PreviewTest
@Preview(name = "WorkbenchReviewLocalDraft Tonal Dark", showBackground = true)
@Composable
fun WorkbenchReviewLocalDraftTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WorkbenchScreenSample(reviewLocalDraftState())
    }
}


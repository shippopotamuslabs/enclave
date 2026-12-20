package com.browntowndev.enclave.feature.chat.workbench

import app.cash.turbine.test
import com.browntowndev.enclave.application.usecase.cac.ApproveCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.SaveCacEnvironmentDraftUseCase
import com.browntowndev.enclave.core.testing.FakeCacEnvironmentManagementPort
import com.browntowndev.enclave.core.testing.FakeGitHubConnectionPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class WorkbenchViewModelTest {
    private lateinit var gitHubPort: FakeGitHubConnectionPort
    private lateinit var environmentPort: FakeCacEnvironmentManagementPort
    private lateinit var viewModel: WorkbenchViewModel

    @BeforeEach
    fun setup() {
        gitHubPort = FakeGitHubConnectionPort()
        gitHubPort.seededState =
            GitHubConnectionResult.Success(
                GitHubConnectionState.Connected(
                    accountLogin = "octocat",
                    repositories = listOf("octocat/enclave", "octocat/other"),
                ),
            )
        environmentPort = FakeCacEnvironmentManagementPort()
        viewModel =
            WorkbenchViewModel(
                getGitHubConnection = GetGitHubConnectionUseCase(gitHubPort),
                getGitHubConnectUrl = GetGitHubConnectUrlUseCase(gitHubPort),
                saveEnvironmentDraft = SaveCacEnvironmentDraftUseCase(environmentPort),
                getEnvironmentForApproval = GetCacEnvironmentForApprovalUseCase(environmentPort),
                approveEnvironment = ApproveCacEnvironmentUseCase(environmentPort),
            )
    }

    @Test
    fun repositories_loadIntoPicker() =
        runTest {
            advanceUntilIdle()
            val setup = viewModel.uiState.value.step as? WorkbenchStepUi.Setup
            assertEquals(
                GitHubRepoPickerUiState.Ready(listOf("octocat/enclave", "octocat/other")),
                setup?.repoPicker,
            )
        }

    @Test
    fun setupWithAgent_emitsNavigateToChatForSelectedRepository() =
        runTest {
            advanceUntilIdle()
            viewModel.onRepositorySelected("octocat/enclave")
            viewModel.events.test {
                viewModel.onSetupWithAgent()
                assertEquals(WorkbenchEvent.NavigateToChat("octocat/enclave"), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    /** Selects the repo and opens the manual form. */
    private fun arrangeManualForm() {
        viewModel.onRepositorySelected("octocat/enclave")
        viewModel.onManualConfigure()
    }

    /** Selects the repo, opens the manual form, fills a valid draft, and saves it. */
    private fun arrangeSavedDraft() {
        arrangeManualForm()
        viewModel.onNameChange("enclave-dev")
        viewModel.onSetupScriptChange("./scripts/setup.sh")
        viewModel.onSave()
    }

    @Test
    fun save_validDraft_movesToReviewWithHashAndPendingStatus() =
        runTest {
            advanceUntilIdle()
            arrangeManualForm()
            viewModel.onNameChange("enclave-dev")
            viewModel.onSetupScriptChange("./scripts/setup.sh")
            viewModel.onComputeOptionSelected(CacComputeOptionUi.Medium)
            viewModel.onSave()
            advanceUntilIdle()
            val state = viewModel.uiState.value
            val reviewStep = state.step as? WorkbenchStepUi.Review
            assertTrue(reviewStep != null)
            val review = reviewStep!!.review
            assertTrue(review != null)
            assertEquals("enclave-dev", review!!.name)
            assertEquals("octocat/enclave", review.repoSlug)
            assertEquals(CacComputeOptionUi.Medium, review.computeOption)
            assertEquals(4, review.vcpu)
            assertEquals(8, review.ramGb)
            assertEquals(64, review.scriptHash.length)
            assertEquals(CacEnvironmentReviewStatusUi.PendingApproval, review.status)
        }

    @Test
    fun save_blankFields_showsMappedValidationErrors() =
        runTest {
            advanceUntilIdle()
            viewModel.onRepositorySelected("octocat/enclave")
            viewModel.onManualConfigure()
            viewModel.onSave()
            advanceUntilIdle()
            val errors =
                (viewModel.uiState.value.step as? WorkbenchStepUi.ManualForm)?.form?.errors.orEmpty()
            assertTrue(CacEnvironmentFormErrorUi.BlankName in errors)
            assertTrue(CacEnvironmentFormErrorUi.BlankSetupScript in errors)
            assertTrue(viewModel.uiState.value.step is WorkbenchStepUi.ManualForm)
        }

    @Test
    fun save_customComputeWithoutNumbers_showsCustomErrorAndDoesNotSave() =
        runTest {
            advanceUntilIdle()
            arrangeManualForm()
            viewModel.onNameChange("enclave-dev")
            viewModel.onSetupScriptChange("./scripts/setup.sh")
            viewModel.onComputeOptionSelected(CacComputeOptionUi.Custom)
            viewModel.onSave()
            advanceUntilIdle()
            assertTrue(
                CacEnvironmentFormErrorUi.InvalidCustomCompute in
                    (viewModel.uiState.value.step as? WorkbenchStepUi.ManualForm)?.form?.errors.orEmpty(),
            )
            assertTrue(viewModel.uiState.value.step is WorkbenchStepUi.ManualForm)
        }

    @Test
    fun approve_afterSave_marksReviewApproved() =
        runTest {
            advanceUntilIdle()
            arrangeSavedDraft()
            advanceUntilIdle()
            viewModel.onApprove()
            advanceUntilIdle()
            assertEquals(
                CacEnvironmentReviewStatusUi.Approved,
                (viewModel.uiState.value.step as? WorkbenchStepUi.Review)?.review?.status,
            )
        }

    @Test
    fun openReview_unknownEnvironment_showsNotFound() =
        runTest {
            advanceUntilIdle()
            viewModel.openReview("missing-env")
            advanceUntilIdle()
            val failedStep = viewModel.uiState.value.step as? WorkbenchStepUi.ReviewFailed
            assertTrue(failedStep != null)
            assertEquals(WorkbenchMessageUi.ReviewNotFound, failedStep!!.message)
        }

    @Test
    fun openReview_savedEnvironment_loadsReviewAndApproves() =
        runTest {
            advanceUntilIdle()
            arrangeSavedDraft()
            advanceUntilIdle()
            viewModel.openReview("enclave-dev")
            advanceUntilIdle()
            assertEquals(
                "enclave-dev",
                (viewModel.uiState.value.step as? WorkbenchStepUi.Review)?.review?.name,
            )
            viewModel.onApprove()
            advanceUntilIdle()
            assertEquals(
                CacEnvironmentReviewStatusUi.Approved,
                (viewModel.uiState.value.step as? WorkbenchStepUi.Review)?.review?.status,
            )
        }
}

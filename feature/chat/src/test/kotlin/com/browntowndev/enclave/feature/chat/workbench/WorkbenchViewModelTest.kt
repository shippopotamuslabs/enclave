package com.browntowndev.enclave.feature.chat.workbench

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.application.usecase.cac.ApproveCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentSummariesUseCase
import com.browntowndev.enclave.application.usecase.cac.PublishCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.cac.SaveCacEnvironmentDraftUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.testing.FakeCacEnvironmentManagementPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeGitHubConnectionPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class WorkbenchViewModelTest {
    private lateinit var gitHubPort: FakeGitHubConnectionPort
    private lateinit var environmentPort: FakeCacEnvironmentManagementPort
    private lateinit var errorHandler: FakeViewModelErrorHandler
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
        errorHandler = FakeViewModelErrorHandler()
        viewModel = buildViewModel()
        viewModel.connectionCoordinator.loadRepositories()
    }

    private fun buildViewModel(
        port: CacEnvironmentManagementPort = environmentPort,
        entitlement: EntitlementState = EntitlementState.Entitled(),
    ): WorkbenchViewModel =
        WorkbenchViewModel(
            connectionDeps = WorkbenchConnectionDeps(
            getGitHubConnection = GetGitHubConnectionUseCase(gitHubPort),
            getGitHubConnectUrl = GetGitHubConnectUrlUseCase(gitHubPort),
            saveEnvironmentDraft = SaveCacEnvironmentDraftUseCase(port),
            ),
            environmentDeps = WorkbenchEnvironmentDeps(
            getEnvironmentForApproval = GetCacEnvironmentForApprovalUseCase(port),
            approveEnvironment = ApproveCacEnvironmentUseCase(port),
            publishEnvironment = PublishCacEnvironmentUseCase(port),
            listEnvironments = ListCacEnvironmentSummariesUseCase(port),
            ),
            observeEntitlementState = ObserveEntitlementStateUseCase(FakeEntitlementPort(entitlement)),
            errorHandler = errorHandler,
        )

    private fun TestScope.subscribeUiState() {
        backgroundScope.launch { viewModel.uiState.collect {} }
    }

    private fun workbenchViewModel(entitlement: EntitlementState): WorkbenchViewModel =
        buildViewModel(entitlement = entitlement)

    @Test
    fun repositories_loadIntoPicker() =
        runTest {
            subscribeUiState()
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
            viewModel.setupCoordinator.onRepositorySelected("octocat/enclave")
            viewModel.events.test {
                viewModel.setupCoordinator.onSetupWithAgent()
                assertEquals(WorkbenchEvent.NavigateToChat("octocat/enclave"), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    /** Selects the repo and opens the manual form. */
    private fun arrangeManualForm() {
        viewModel.setupCoordinator.onRepositorySelected("octocat/enclave")
        viewModel.setupCoordinator.onManualConfigure()
    }

    /** Selects the repo, opens the manual form, fills a valid draft, and saves it. */
    private fun arrangeSavedDraft() {
        arrangeManualForm()
        viewModel.formCoordinator.onNameChange("enclave-dev")
        viewModel.formCoordinator.onSetupScriptChange("./scripts/setup.sh")
        viewModel.formCoordinator.onSave()
    }

    @Test
    fun save_validDraft_movesToReviewWithHashAndPendingStatus() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            arrangeManualForm()
            viewModel.formCoordinator.onNameChange("enclave-dev")
            viewModel.formCoordinator.onSetupScriptChange("./scripts/setup.sh")
            viewModel.formCoordinator.onComputeOptionSelected(CacComputeOptionUi.Medium)
            viewModel.formCoordinator.onSave()
            advanceUntilIdle()
            val state = viewModel.uiState.value
            val reviewStep = state.step as? WorkbenchStepUi.Review
            assertTrue(reviewStep != null)
            val review = reviewStep!!.review
            assertTrue(review != null)
            assertEquals("enclave-dev", review!!.name)
            assertEquals("octocat/enclave", review.repoSlug)
            assertEquals(null, review.computeOption)
            assertEquals(null, review.vcpu)
            assertEquals(null, review.ramGb)
            assertEquals(com.browntowndev.enclave.domain.model.cac.CacComputeSpec.Medium, environmentPort.computeSpecFor("enclave-dev"))
            assertEquals(64, review.scriptHash.length)
            assertEquals(CacEnvironmentReviewStatusUi.PendingApproval, review.status)
        }

    @Test
    fun toReviewUi_localDraft_mapsMediumComputeSpec() {
        val localDraft =
            CacEnvironmentApprovalSummary.LocalDraft(
                name = "enclave-dev",
                repoSlug = "octocat/enclave",
                setupScript = "./scripts/setup.sh",
                computeSpec = CacComputeSpec.Medium,
            )
        val review = localDraft.toReviewUi()
        assertEquals(CacComputeOptionUi.Medium, review.computeOption)
        assertEquals(4, review.vcpu)
        assertEquals(8, review.ramGb)
    }

    @Test
    fun save_blankFields_showsMappedValidationErrors() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            viewModel.setupCoordinator.onRepositorySelected("octocat/enclave")
            viewModel.setupCoordinator.onManualConfigure()
            viewModel.formCoordinator.onSave()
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
            subscribeUiState()
            advanceUntilIdle()
            arrangeManualForm()
            viewModel.formCoordinator.onNameChange("enclave-dev")
            viewModel.formCoordinator.onSetupScriptChange("./scripts/setup.sh")
            viewModel.formCoordinator.onComputeOptionSelected(CacComputeOptionUi.Custom)
            viewModel.formCoordinator.onSave()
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
            subscribeUiState()
            advanceUntilIdle()
            arrangeSavedDraft()
            advanceUntilIdle()
            viewModel.reviewCoordinator.onApprove()
            advanceUntilIdle()
            assertEquals(
                CacEnvironmentReviewStatusUi.Approved,
                (viewModel.uiState.value.step as? WorkbenchStepUi.Review)?.review?.status,
            )
        }

    @Test
    fun openReview_unknownEnvironment_showsNotFound() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            viewModel.reviewCoordinator.openReview("missing-env")
            advanceUntilIdle()
            val failedStep = viewModel.uiState.value.step as? WorkbenchStepUi.ReviewFailed
            assertTrue(failedStep != null)
            assertEquals(WorkbenchMessageUi.ReviewNotFound, failedStep!!.message)
        }

    @Test
    fun openReview_savedEnvironment_loadsReviewAndApproves() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            arrangeSavedDraft()
            advanceUntilIdle()
            viewModel.reviewCoordinator.openReview("enclave-dev")
            advanceUntilIdle()
            assertEquals(
                "enclave-dev",
                (viewModel.uiState.value.step as? WorkbenchStepUi.Review)?.review?.name,
            )
            viewModel.reviewCoordinator.onApprove()
            advanceUntilIdle()
            assertEquals(
                CacEnvironmentReviewStatusUi.Approved,
                (viewModel.uiState.value.step as? WorkbenchStepUi.Review)?.review?.status,
            )
        }

    @Test
    fun signedOut_hidesWorkbenchAndMarksSignedOut() =
        runTest {
            viewModel = workbenchViewModel(EntitlementState.SignedOut)
            subscribeUiState()
            viewModel.connectionCoordinator.loadRepositories()
            advanceUntilIdle()
            val state = viewModel.uiState.value
            assertEquals(CacAccessUi.Hidden, state.access)
            assertTrue(state.signedOut)
            val setup = state.step as? WorkbenchStepUi.Setup
            assertEquals(GitHubRepoPickerUiState.Loading, setup?.repoPicker)
            assertTrue(setup?.repoPicker !is GitHubRepoPickerUiState.Ready)
        }

    @Test
    fun notEntitled_showsPaywallAndDoesNotLoadRepositories() =
        runTest {
            viewModel = workbenchViewModel(EntitlementState.NotEntitled)
            subscribeUiState()
            viewModel.connectionCoordinator.loadRepositories()
            advanceUntilIdle()
            val state = viewModel.uiState.value
            assertEquals(CacAccessUi.Paywall, state.access)
            assertFalse(state.signedOut)
            val setup = state.step as? WorkbenchStepUi.Setup
            assertEquals(GitHubRepoPickerUiState.Loading, setup?.repoPicker)
            assertTrue(setup?.repoPicker !is GitHubRepoPickerUiState.Ready)
        }

    private fun daemonSummary(
        name: String = "enclave-dev",
        status: CacEnvironmentStatus = CacEnvironmentStatus.PENDING_APPROVAL,
        publishError: String? = null,
        version: Int = 2,
        checkpointRef: String? = null,
        revisionToken: String = "tok-seed",
    ): CacEnvironmentApprovalSummary.Daemon =
        CacEnvironmentApprovalSummary.Daemon(
            name = name,
            repoSlug = "octocat/enclave",
            setupScript = "./scripts/setup.sh",
            status = status,
            scriptHash = "hash-$name",
            revisionToken = revisionToken,
            scriptRevision = 1,
            version = version,
            checkpointRef = checkpointRef,
            publishError = publishError,
        )

    private fun review(): WorkbenchReviewUi? = (viewModel.uiState.value.step as? WorkbenchStepUi.Review)?.review

    private fun setupRows(): List<WorkbenchEnvironmentRowUi>? =
        ((viewModel.uiState.value.step as? WorkbenchStepUi.Setup)?.environments
            as? WorkbenchEnvironmentListUiState.Ready)?.rows

    @Test
    fun loadRepositories_populatesEnvironmentRows() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.seedEnvironment(
                daemonSummary(version = 3, checkpointRef = "ckpt-3"),
            )
            environmentPort.seedEnvironment(
                CacEnvironmentApprovalSummary.LocalDraft(
                    name = "local-env",
                    repoSlug = "octocat/other",
                    setupScript = "./local.sh",
                    computeSpec = CacComputeSpec.Small,
                ),
            )
            viewModel.connectionCoordinator.loadRepositories()
            advanceUntilIdle()
            val setup = viewModel.uiState.value.step as? WorkbenchStepUi.Setup
            assertEquals(
                GitHubRepoPickerUiState.Ready(listOf("octocat/enclave", "octocat/other")),
                setup?.repoPicker,
            )
            assertEquals(
                listOf(
                    WorkbenchEnvironmentRowUi(
                        name = "enclave-dev",
                        repoSlug = "octocat/enclave",
                        status = CacEnvironmentReviewStatusUi.PendingApproval,
                        version = 3,
                        checkpointRef = "ckpt-3",
                    ),
                    WorkbenchEnvironmentRowUi(
                        name = "local-env",
                        repoSlug = "octocat/other",
                        status = CacEnvironmentReviewStatusUi.Draft,
                        isLocalDraft = true,
                    ),
                ),
                setupRows(),
            )
        }

    @Test
    fun loadRepositories_environmentFailure_keepsRepoPickerAndReports() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.remoteError = CacRemoteException.Unreachable()
            viewModel.connectionCoordinator.loadRepositories()
            advanceUntilIdle()
            environmentPort.remoteError = null
            val setup = viewModel.uiState.value.step as? WorkbenchStepUi.Setup
            assertEquals(
                GitHubRepoPickerUiState.Ready(listOf("octocat/enclave", "octocat/other")),
                setup?.repoPicker,
            )
            assertTrue(setup?.environments is WorkbenchEnvironmentListUiState.Failed)
            assertTrue(WORKBENCH_ENVIRONMENTS_LOAD_OPERATION in errorHandler.handledOperationNames)
        }

    @Test
    fun publish_fromApproved_movesToPublishing() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            arrangeSavedDraft()
            advanceUntilIdle()
            viewModel.reviewCoordinator.onPublish()
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.PendingApproval, review()?.status)
            viewModel.reviewCoordinator.onApprove()
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.Approved, review()?.status)
            viewModel.reviewCoordinator.onPublish()
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            assertFalse(review()?.isPublishing ?: true)
            assertEquals(null, review()?.publishError)
            assertEquals(
                CacEnvironmentStatus.PUBLISHING,
                environmentPort.getEnvironmentForApproval("enclave-dev")?.status,
            )
            environmentPort.markPublished("enclave-dev")
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Published, review()?.status)
        }

    @Test
    fun publish_withPublishError_retriesAndClearsError() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.seedEnvironment(
                daemonSummary(status = CacEnvironmentStatus.APPROVED, publishError = "daemon blew up"),
            )
            viewModel.reviewCoordinator.openReview("enclave-dev")
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.Approved, review()?.status)
            assertEquals("daemon blew up", review()?.publishError)
            assertEquals(2, review()?.version)
            viewModel.reviewCoordinator.onPublish()
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            assertEquals(null, review()?.publishError)
            environmentPort.markPublished("enclave-dev")
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Published, review()?.status)
            assertEquals("checkpoint-1", review()?.checkpointRef)
        }

    @Test
    fun submitLocalDraft_localDraftReview_savesToPendingApproval() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.seedEnvironment(
                CacEnvironmentApprovalSummary.LocalDraft(
                    name = "local-env",
                    repoSlug = "octocat/enclave",
                    setupScript = "./scripts/setup.sh",
                    computeSpec = CacComputeSpec.Medium,
                ),
            )
            viewModel.reviewCoordinator.openReview("local-env")
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.Draft, review()?.status)
            assertEquals(CacComputeOptionUi.Medium, review()?.computeOption)
            viewModel.reviewCoordinator.onSubmitLocalDraft()
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.PendingApproval, review()?.status)
            assertEquals(null, review()?.computeOption)
            assertEquals(64, review()?.scriptHash?.length)
            assertEquals(CacComputeSpec.Medium, environmentPort.computeSpecFor("local-env"))
            viewModel.reviewCoordinator.onApprove()
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.Approved, review()?.status)
        }

    @Test
    fun publish_fromPendingApprovalWithPublishError_isNoOp() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.seedEnvironment(
                daemonSummary(status = CacEnvironmentStatus.PENDING_APPROVAL, publishError = "daemon blew up"),
            )
            viewModel.reviewCoordinator.openReview("enclave-dev")
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.PendingApproval, review()?.status)
            assertEquals("daemon blew up", review()?.publishError)
            val before = review()
            viewModel.reviewCoordinator.onPublish()
            advanceUntilIdle()
            assertEquals(before, review())
            assertEquals(CacEnvironmentReviewStatusUi.PendingApproval, review()?.status)
            assertEquals("daemon blew up", review()?.publishError)
        }

    @Test
    fun polling_publishingToPublished_updatesReviewRowsAndStops() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.seedEnvironment(daemonSummary(status = CacEnvironmentStatus.PUBLISHING))
            viewModel.reviewCoordinator.openReview("enclave-dev")
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            environmentPort.markPublished("enclave-dev")
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Published, review()?.status)
            assertEquals("checkpoint-1", review()?.checkpointRef)
            assertEquals(2, review()?.version)
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS * 3)
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Published, review()?.status)
            assertEquals("checkpoint-1", review()?.checkpointRef)
            assertEquals(2, review()?.version)
            viewModel.setupCoordinator.onBackToSetup()
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.Published, setupRows()?.firstOrNull()?.status)
            assertEquals("checkpoint-1", setupRows()?.firstOrNull()?.checkpointRef)
        }

    @Test
    fun polling_onBackToSetup_stopsReviewPolling() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.seedEnvironment(daemonSummary(status = CacEnvironmentStatus.PUBLISHING))
            viewModel.reviewCoordinator.openReview("enclave-dev")
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            viewModel.setupCoordinator.onBackToSetup()
            runCurrent()
            assertTrue(viewModel.uiState.value.step is WorkbenchStepUi.Setup)
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, setupRows()?.firstOrNull()?.status)
            environmentPort.markPublished("enclave-dev")
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Published, setupRows()?.firstOrNull()?.status)
            assertEquals("checkpoint-1", setupRows()?.firstOrNull()?.checkpointRef)
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS * 2 + 1)
            runCurrent()
            assertTrue(viewModel.uiState.value.step is WorkbenchStepUi.Setup)
            assertEquals(CacEnvironmentReviewStatusUi.Published, setupRows()?.firstOrNull()?.status)
            assertEquals("checkpoint-1", setupRows()?.firstOrNull()?.checkpointRef)
        }

    @Test
    fun polling_notFound_movesToReviewFailedAndStops() =
        runTest {
            val disappearingPort = DisappearingEnvironmentPort(environmentPort)
            viewModel = buildViewModel(port = disappearingPort)
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.seedEnvironment(daemonSummary(status = CacEnvironmentStatus.PUBLISHING))
            viewModel.reviewCoordinator.openReview("enclave-dev")
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            disappearingPort.disappear = true
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
            runCurrent()
            val failedStep = viewModel.uiState.value.step as? WorkbenchStepUi.ReviewFailed
            assertTrue(failedStep != null)
            assertEquals(WorkbenchMessageUi.ReviewNotFound, failedStep!!.message)
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS * 2 + 1)
            runCurrent()
            val stillFailed = viewModel.uiState.value.step as? WorkbenchStepUi.ReviewFailed
            assertEquals(WorkbenchMessageUi.ReviewNotFound, stillFailed?.message)
        }

    @Test
    fun polling_repeatedRemoteFailures_stopsAfterCapAndReportsOnce() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.seedEnvironment(daemonSummary(status = CacEnvironmentStatus.PUBLISHING))
            viewModel.reviewCoordinator.openReview("enclave-dev")
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            environmentPort.remoteError = CacRemoteException.Unreachable()
            repeat(WORKBENCH_POLL_MAX_CONSECUTIVE_FAILURES) {
                advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
                runCurrent()
            }
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            assertEquals(
                1,
                errorHandler.handledRequests.count { it.operationName == WORKBENCH_POLL_OPERATION },
            )
            assertEquals(1, errorHandler.handledRequests.size)
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS * 3 + 1)
            runCurrent()
            environmentPort.remoteError = null
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            assertEquals(1, errorHandler.handledRequests.size)
        }

    @Test
    fun submitLocalDraft_blankDaemonToken_proceedsToComputeCheck() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            environmentPort.seedEnvironment(
                daemonSummary(status = CacEnvironmentStatus.DRAFT, revisionToken = "   "),
            )
            viewModel.reviewCoordinator.openReview("enclave-dev")
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.Draft, review()?.status)
            viewModel.reviewCoordinator.onSubmitLocalDraft()
            advanceUntilIdle()
            val step = viewModel.uiState.value.step as? WorkbenchStepUi.Review
            assertEquals(CacEnvironmentReviewStatusUi.Draft, step?.review?.status)
            assertFalse(step?.review?.isSubmittingDraft ?: true)
            assertEquals(WorkbenchMessageUi.SaveFailed, step?.message)
        }

    @Test
    fun publish_remoteFailure_keepsReviewAndReports() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()
            arrangeSavedDraft()
            advanceUntilIdle()
            viewModel.reviewCoordinator.onApprove()
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.Approved, review()?.status)
            environmentPort.remoteError = CacRemoteException.Unreachable()
            viewModel.reviewCoordinator.onPublish()
            advanceUntilIdle()
            environmentPort.remoteError = null
            val step = viewModel.uiState.value.step as? WorkbenchStepUi.Review
            assertEquals(CacEnvironmentReviewStatusUi.Approved, step?.review?.status)
            assertFalse(step?.review?.isPublishing ?: true)
            assertEquals(WorkbenchMessageUi.PublishFailed, step?.message)
            assertTrue(WORKBENCH_PUBLISH_OPERATION in errorHandler.handledOperationNames)
        }

    @Test
    fun approveAndPublish_blankReturnedFields_preserveReviewValues() =
        runTest {
            viewModel = buildViewModel(port = BlankTransitionPort(environmentPort))
            subscribeUiState()
            advanceUntilIdle()
            viewModel.connectionCoordinator.loadRepositories()
            advanceUntilIdle()
            arrangeSavedDraft()
            advanceUntilIdle()
            assertEquals("octocat/enclave", review()?.repoSlug)
            viewModel.reviewCoordinator.onApprove()
            advanceUntilIdle()
            assertEquals(CacEnvironmentReviewStatusUi.Approved, review()?.status)
            assertEquals("octocat/enclave", review()?.repoSlug)
            assertEquals("./scripts/setup.sh", review()?.setupScript)
            viewModel.reviewCoordinator.onPublish()
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Publishing, review()?.status)
            assertEquals("octocat/enclave", review()?.repoSlug)
            assertEquals("./scripts/setup.sh", review()?.setupScript)
            environmentPort.markPublished("enclave-dev")
            advanceTimeBy(WORKBENCH_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(CacEnvironmentReviewStatusUi.Published, review()?.status)
            assertEquals("octocat/enclave", review()?.repoSlug)
            assertEquals("./scripts/setup.sh", review()?.setupScript)
        }

    @Test
    fun `onBrowserOpenFailed surfaces error when picker is disconnected and reports expected failure`() =
        runTest {
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            viewModel.connectionCoordinator.loadRepositories()
            subscribeUiState()
            advanceUntilIdle()

            viewModel.connectionCoordinator.onBrowserOpenFailed(IllegalStateException("no browser"))
            runCurrent()

            val setup = viewModel.uiState.value.step as WorkbenchStepUi.Setup
            assertEquals(
                GitHubRepoPickerUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY),
                setup.repoPicker,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals(WORKBENCH_GITHUB_CONNECT_OPERATION, request.operationName)
            assertEquals(GITHUB_CONNECT_FAILED_COPY, request.userMessage)
            assertTrue(request.devMessage?.contains("IllegalStateException") == true)
        }

    // ENC-1338: Empty (connected, zero repositories) surfaces the
    // connect failure as Failed; it must not read as Disconnected.
    @Test
    fun `onBrowserOpenFailed from empty picker surfaces Failed`() =
        runTest {
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", emptyList()))
            viewModel.connectionCoordinator.loadRepositories()
            subscribeUiState()
            advanceUntilIdle()
            assertEquals(
                GitHubRepoPickerUiState.Empty,
                (viewModel.uiState.value.step as WorkbenchStepUi.Setup).repoPicker,
            )

            viewModel.connectionCoordinator.onBrowserOpenFailed(IllegalStateException("no browser"))
            runCurrent()

            assertEquals(
                GitHubRepoPickerUiState.Failed(GITHUB_CONNECT_FAILED_COPY),
                (viewModel.uiState.value.step as WorkbenchStepUi.Setup).repoPicker,
            )
        }

    // ENC-1338: a connect-URL fetch failure from Empty routes through
    // onBrowserOpenFailed instead of dropping the tap silently.
    @Test
    fun `onConnectGitHub fetch failure from empty picker surfaces Failed and opens nothing`() =
        runTest {
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", emptyList()))
            gitHubPort.seededConnectUrl = GitHubConnectionResult.Success("")
            viewModel.connectionCoordinator.loadRepositories()
            subscribeUiState()
            advanceUntilIdle()

            val opened = mutableListOf<String>()
            viewModel.connectionCoordinator.onConnectGitHub { opened.add(it) }
            advanceUntilIdle()

            assertTrue(opened.isEmpty())
            assertEquals(
                GitHubRepoPickerUiState.Failed(GITHUB_CONNECT_FAILED_COPY),
                (viewModel.uiState.value.step as WorkbenchStepUi.Setup).repoPicker,
            )
        }

    @Test
    fun `onBrowserOpenFailed does not clobber Ready picker state`() =
        runTest {
            subscribeUiState()
            advanceUntilIdle()

            viewModel.connectionCoordinator.onBrowserOpenFailed(IllegalStateException("stale"))
            runCurrent()

            val setup = viewModel.uiState.value.step as WorkbenchStepUi.Setup
            assertEquals(
                GitHubRepoPickerUiState.Ready(listOf("octocat/enclave", "octocat/other")),
                setup.repoPicker,
            )
            assertEquals(1, errorHandler.handledRequests.size)
        }
}

/** Delegating port that blanks repo/script on approve/publish results (ENC-1132). */
private class BlankTransitionPort(
    private val delegate: FakeCacEnvironmentManagementPort,
) : CacEnvironmentManagementPort {
    override suspend fun saveEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary =
        delegate.saveEnvironmentDraft(draft)

    override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? =
        delegate.getEnvironmentForApproval(name)

    override suspend fun createEnvironment(
        name: String,
        repoSlug: String,
    ): CacEnvironmentApprovalSummary = delegate.createEnvironment(name, repoSlug)

    override suspend fun approveEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary =
        (delegate.approveEnvironment(name, expectedRevisionToken) as CacEnvironmentApprovalSummary.Daemon)
            .copy(repoSlug = "", setupScript = "")

    override suspend fun publishEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary =
        (delegate.publishEnvironment(name, expectedRevisionToken) as CacEnvironmentApprovalSummary.Daemon)
            .copy(repoSlug = "", setupScript = "")

    override suspend fun listEnvironments(): List<CacEnvironmentApprovalSummary> = delegate.listEnvironments()

    override suspend fun listEnvironmentBranches(
        name: String,
    ): com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList = delegate.listEnvironmentBranches(name)
}

/** Delegating port whose environments disappear on demand, for poll NotFound (ENC-1132). */
private class DisappearingEnvironmentPort(
    private val delegate: FakeCacEnvironmentManagementPort,
) : CacEnvironmentManagementPort {
    var disappear: Boolean = false

    override suspend fun saveEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary =
        delegate.saveEnvironmentDraft(draft)

    override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? =
        if (disappear) null else delegate.getEnvironmentForApproval(name)

    override suspend fun createEnvironment(
        name: String,
        repoSlug: String,
    ): CacEnvironmentApprovalSummary = delegate.createEnvironment(name, repoSlug)

    override suspend fun approveEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary = delegate.approveEnvironment(name, expectedRevisionToken)

    override suspend fun publishEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary = delegate.publishEnvironment(name, expectedRevisionToken)

    override suspend fun listEnvironments(): List<CacEnvironmentApprovalSummary> = delegate.listEnvironments()

    override suspend fun listEnvironmentBranches(
        name: String,
    ): com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList = delegate.listEnvironmentBranches(name)
}

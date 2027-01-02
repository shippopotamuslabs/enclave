package com.browntowndev.enclave.feature.chat.components

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.CacBranchRowUi
import com.browntowndev.enclave.feature.chat.CacBranchesLoadStateUi
import com.browntowndev.enclave.feature.chat.CacCheckpointBranchGroupUi
import com.browntowndev.enclave.feature.chat.CacCheckpointItemUi
import com.browntowndev.enclave.feature.chat.CacCheckpointsLoadStateUi
import com.browntowndev.enclave.feature.chat.CacChooserDrillDownActions
import com.browntowndev.enclave.feature.chat.CacChooserModeUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacRestoreStateUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class CacSessionChooserDrillDownUiTest {
    private val repoEnv =
        WorkbenchEnvironmentRowUi(
            name = "python-documents-data",
            repoSlug = "shippopotamuslabs/python-documents-data",
            status = CacEnvironmentReviewStatusUi.Published,
            version = 3,
            checkpointRef = "env-py-32efe3b4",
        )

    private val noRepoEnv =
        WorkbenchEnvironmentRowUi(
            name = "default",
            repoSlug = "",
            status = CacEnvironmentReviewStatusUi.Published,
            version = 1,
        )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun freshModeShowsMetadataAndStartSessionCta(): TestResult =
        runComposeUiTest {
            val detail =
                CacChooserStepUi.EnvironmentDetail(
                    environmentName = repoEnv.name,
                    mode = CacChooserModeUi.FRESH,
                    branchesState =
                        CacBranchesLoadStateUi.Loaded(
                            defaultBranch = "main",
                            branches = listOf(CacBranchRowUi("main", "abc1234", isDefault = true)),
                        ),
                )
            setContent {
                EnclaveTheme {
                    CacSessionChooserContent(
                        chooser = CacSessionChooserUiState(environments = listOf(repoEnv), selectedEnvironment = repoEnv.name, step = detail),
                        onEnvironmentSelected = {},
                        onStartClick = {},
                    )
                }
            }

            onNodeWithText("FRESH SESSION").assertIsDisplayed()
            onNodeWithText("python-documents-data · Fresh · main").assertIsDisplayed()
            onNodeWithText("Start session").assertIsDisplayed()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun branchModeShowsLiveBranchesAndStartOnBranchCta(): TestResult =
        runComposeUiTest {
            val detail =
                CacChooserStepUi.EnvironmentDetail(
                    environmentName = repoEnv.name,
                    mode = CacChooserModeUi.BRANCH,
                    selectedBranch = "feat/checkpoint-sheet",
                    branchesState =
                        CacBranchesLoadStateUi.Loaded(
                            defaultBranch = "main",
                            branches =
                                listOf(
                                    CacBranchRowUi("main", "abc1234", isDefault = true),
                                    CacBranchRowUi("feat/checkpoint-sheet", "def5678"),
                                ),
                        ),
                )
            setContent {
                EnclaveTheme {
                    CacSessionChooserContent(
                        chooser = CacSessionChooserUiState(environments = listOf(repoEnv), selectedEnvironment = repoEnv.name, step = detail),
                        onEnvironmentSelected = {},
                        onStartClick = {},
                    )
                }
            }

            onNode(hasClickAction() and hasText("feat/checkpoint-sheet"))
                .assertIsDisplayed()
                .assertHeightIsAtLeast(56.dp)
            onNodeWithText("Start on feat/checkpoint-sheet").assertIsDisplayed()
            onNodeWithText("default").assertIsDisplayed()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun resumeModeShowsUpstreamDeletedCalloutBadgesAndResumeCta(): TestResult =
        runComposeUiTest {
            val item =
                CacCheckpointItemUi(
                    checkpointId = "cp-1",
                    branch = "feat/old-branch",
                    title = "Remote session drill-down layout",
                    takenAtLabel = "Jan 2, 2027 · 12:42 AM",
                    takenAtEpochMs = 1_000L,
                    dirtyAtCapture = true,
                    daysUntilExpiry = 29,
                    isExpired = false,
                    isUpstreamDeleted = true,
                )
            val detail =
                CacChooserStepUi.EnvironmentDetail(
                    environmentName = repoEnv.name,
                    mode = CacChooserModeUi.RESUME,
                    selectedCheckpointId = "cp-1",
                    checkpointsState =
                        CacCheckpointsLoadStateUi.Loaded(
                            groups = listOf(CacCheckpointBranchGroupUi("feat/old-branch", listOf(item), isUpstreamDeleted = true, allExpired = false)),
                            hasAnyActive = true,
                            hasAnyExpired = false,
                        ),
                )
            setContent {
                EnclaveTheme {
                    CacSessionChooserContent(
                        chooser = CacSessionChooserUiState(environments = listOf(repoEnv), selectedEnvironment = repoEnv.name, step = detail),
                        onEnvironmentSelected = {},
                        onStartClick = {},
                    )
                }
            }

            onNodeWithText("Upstream deleted").assertIsDisplayed()
            onNodeWithText("Local branch kept").assertIsDisplayed()
            onNodeWithText("Dirty").assertIsDisplayed()
            onNodeWithText("Expires in 29d").assertIsDisplayed()
            onNodeWithText("Resume checkpoint").assertIsDisplayed()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun edgeStatesNoCheckpointsAndAllExpiredRenderDistinctCopy(): TestResult =
        runComposeUiTest {
            val emptyDetail =
                CacChooserStepUi.EnvironmentDetail(
                    environmentName = repoEnv.name,
                    mode = CacChooserModeUi.RESUME,
                    checkpointsState = CacCheckpointsLoadStateUi.Loaded(emptyList(), hasAnyActive = false, hasAnyExpired = false),
                )
            setContent {
                EnclaveTheme {
                    CacSessionChooserContent(
                        chooser = CacSessionChooserUiState(environments = listOf(repoEnv), selectedEnvironment = repoEnv.name, step = emptyDetail),
                        onEnvironmentSelected = {},
                        onStartClick = {},
                    )
                }
            }
            onNodeWithText("No checkpoints yet.").assertIsDisplayed()
            onNodeWithText("Resume checkpoint").assertIsNotEnabled()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun edgeStateAllExpiredShowsBannerAndDisablesResume(): TestResult =
        runComposeUiTest {
            val expiredItem =
                CacCheckpointItemUi(
                    checkpointId = "cp-old",
                    branch = "feat/old",
                    title = "Old session",
                    takenAtLabel = "Dec 1, 2026 · 10:00 AM",
                    takenAtEpochMs = 1_000L,
                    dirtyAtCapture = false,
                    daysUntilExpiry = 0,
                    isExpired = true,
                    isUpstreamDeleted = false,
                )
            val detail =
                CacChooserStepUi.EnvironmentDetail(
                    environmentName = repoEnv.name,
                    mode = CacChooserModeUi.RESUME,
                    checkpointsState =
                        CacCheckpointsLoadStateUi.Loaded(
                            groups = listOf(CacCheckpointBranchGroupUi("feat/old", listOf(expiredItem), isUpstreamDeleted = false, allExpired = true)),
                            hasAnyActive = false,
                            hasAnyExpired = true,
                        ),
                )
            setContent {
                EnclaveTheme {
                    CacSessionChooserContent(
                        chooser = CacSessionChooserUiState(environments = listOf(repoEnv), selectedEnvironment = repoEnv.name, step = detail),
                        onEnvironmentSelected = {},
                        onStartClick = {},
                    )
                }
            }
            onNodeWithText("All checkpoints expired.").assertIsDisplayed()
            onNodeWithText("Clean").assertIsDisplayed()
            onNodeWithText("Expired").assertIsDisplayed()
            onNodeWithText("Resume checkpoint").assertIsNotEnabled()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun edgeStateNoRepoHidesBranchAndResumePills(): TestResult =
        runComposeUiTest {
            val detail =
                CacChooserStepUi.EnvironmentDetail(
                    environmentName = noRepoEnv.name,
                    mode = CacChooserModeUi.FRESH,
                )
            setContent {
                EnclaveTheme {
                    CacSessionChooserContent(
                        chooser = CacSessionChooserUiState(environments = listOf(noRepoEnv), selectedEnvironment = noRepoEnv.name, step = detail),
                        onEnvironmentSelected = {},
                        onStartClick = {},
                    )
                }
            }
            onAllNodesWithText("From a branch").assertCountEquals(0)
            onAllNodesWithText("Resume").assertCountEquals(0)
            onNodeWithText("Start session").assertIsDisplayed()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun edgeStateRestoringShowsProgressAndDisablesCta(): TestResult =
        runComposeUiTest {
            val detail =
                CacChooserStepUi.EnvironmentDetail(
                    environmentName = repoEnv.name,
                    mode = CacChooserModeUi.RESUME,
                    selectedCheckpointId = "cp-1",
                    restoreState = CacRestoreStateUi.Restoring("cp-1"),
                )
            setContent {
                EnclaveTheme {
                    CacSessionChooserContent(
                        chooser = CacSessionChooserUiState(environments = listOf(repoEnv), selectedEnvironment = repoEnv.name, step = detail),
                        onEnvironmentSelected = {},
                        onStartClick = {},
                    )
                }
            }
            onNodeWithText("Restoring checkpoint…").assertIsDisplayed()
            onNodeWithText("Resume checkpoint").assertIsNotEnabled()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun edgeStateRestoreFailedShowsNamedErrorNoFallbackAndCallbacks(): TestResult =
        runComposeUiTest {
            var backClicked = false
            var retryClicked = false
            val detail =
                CacChooserStepUi.EnvironmentDetail(
                    environmentName = repoEnv.name,
                    mode = CacChooserModeUi.RESUME,
                    selectedCheckpointId = "cp-exp",
                    restoreState = CacRestoreStateUi.Failed("cp-exp", "checkpoint_expired", "Expired on Jan 1"),
                )
            setContent {
                EnclaveTheme {
                    CacSessionChooserContent(
                        chooser = CacSessionChooserUiState(environments = listOf(repoEnv), selectedEnvironment = repoEnv.name, step = detail),
                        onEnvironmentSelected = {},
                        onStartClick = {},
                        drillDownActions =
                            CacChooserDrillDownActions(
                                onDrillDownBack = { backClicked = true },
                                onRetryRestore = { retryClicked = true },
                            ),
                    )
                }
            }
            onNodeWithText("Couldn’t restore checkpoint").assertIsDisplayed()
            onNodeWithText("checkpoint_expired: Expired on Jan 1").assertIsDisplayed()
            onNodeWithText("No silent fallback").assertIsDisplayed()
            onNodeWithText("Back").performClick()
            onNodeWithText("Retry restore").performClick()
            assertTrue(backClicked)
            assertTrue(retryClicked)
        }
}

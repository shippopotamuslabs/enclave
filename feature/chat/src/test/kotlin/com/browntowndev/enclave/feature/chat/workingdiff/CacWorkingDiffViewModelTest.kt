package com.browntowndev.enclave.feature.chat.workingdiff

import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.application.usecase.cac.FetchCacWorkingDiffUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatWorkingDiffUseCase
import com.browntowndev.enclave.application.usecase.cac.GetChatCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacWorkingDiffPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffLoadUi
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.feature.chat.CacAccessUi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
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
class CacWorkingDiffViewModelTest {
    private lateinit var port: FakeCacWorkingDiffPort
    private lateinit var bindingStore: FakeCacChatBindingStorePort
    private lateinit var entitlementPort: FakeEntitlementPort
    private val errorHandler = FakeViewModelErrorHandler()
    private lateinit var viewModel: CacWorkingDiffViewModel

    @BeforeEach
    fun setup() {
        errorHandler.handledRequests.clear()
        port = FakeCacWorkingDiffPort()
        bindingStore = FakeCacChatBindingStorePort()
        entitlementPort = FakeEntitlementPort(EntitlementState.Entitled())
        viewModel = workingDiffViewModel(FetchCacWorkingDiffUseCase(port))
    }

    @Test
    fun dirtySession_loadsReadyDiff() =
        runTest {
            subscribeUiState()
            seedBinding(CacWorkingDiffFixtures.CHAT_ID, CacWorkingDiffFixtures.SESSION_ID)
            viewModel.load(CacWorkingDiffFixtures.CHAT_ID)
            advanceUntilIdle()
            val loaded = viewModel.uiState.value.screen as CacWorkingDiffScreenState.Loaded
            assertTrue(loaded.load is CacWorkingDiffLoadUi.Ready)
        }

    @Test
    fun dirtySession_startsCollapsedAndToggleExpandsRows() =
        runTest {
            subscribeUiState()
            seedBinding(CacWorkingDiffFixtures.CHAT_ID, CacWorkingDiffFixtures.SESSION_ID)
            viewModel.load(CacWorkingDiffFixtures.CHAT_ID)
            advanceUntilIdle()
            val ready =
                (viewModel.uiState.value.screen as CacWorkingDiffScreenState.Loaded).load
                    as CacWorkingDiffLoadUi.Ready
            assertEquals(2, ready.rows.size)
            assertTrue(ready.rows.none { it.expanded })

            viewModel.onToggleExpanded("README.md")
            val expanded =
                (viewModel.uiState.value.screen as CacWorkingDiffScreenState.Loaded).load
                    as CacWorkingDiffLoadUi.Ready
            assertTrue(expanded.rows.single { it.path == "README.md" }.expanded)
            assertFalse(expanded.rows.single { it.path != "README.md" }.expanded)

            viewModel.onToggleExpanded("README.md")
            val collapsed =
                (viewModel.uiState.value.screen as CacWorkingDiffScreenState.Loaded).load
                    as CacWorkingDiffLoadUi.Ready
            assertTrue(collapsed.rows.none { it.expanded })
        }

    @Test
    fun environment_comesFromTheChatBinding() =
        runTest {
            subscribeUiState()
            seedBinding(CacWorkingDiffFixtures.CHAT_ID, CacWorkingDiffFixtures.SESSION_ID)
            viewModel.load(CacWorkingDiffFixtures.CHAT_ID)
            advanceUntilIdle()
            assertEquals("stratum", viewModel.uiState.value.environment)
        }

    @Test
    fun cleanSession_loadsCleanDiff() =
        runTest {
            subscribeUiState()
            seedBinding(CacWorkingDiffFixtures.CLEAN_CHAT_ID, CacWorkingDiffFixtures.CLEAN_SESSION_ID)
            viewModel.load(CacWorkingDiffFixtures.CLEAN_CHAT_ID)
            advanceUntilIdle()
            val loaded = viewModel.uiState.value.screen as CacWorkingDiffScreenState.Loaded
            assertTrue(loaded.load is CacWorkingDiffLoadUi.Clean)
        }

    @Test
    fun daemonFailure_mapsToDaemonErrorAndReportsExceptional() =
        runTest {
            subscribeUiState()
            seedBinding(CacWorkingDiffFixtures.CLEAN_CHAT_ID, CacWorkingDiffFixtures.CLEAN_SESSION_ID)
            port.failure =
                CacWorkingDiffResult.Failure(
                    CacConnectionDiagnostic.TRANSPORT_IO,
                    OperationErrorType.HTTP_5XX,
                )
            viewModel.load(CacWorkingDiffFixtures.CLEAN_CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                CacWorkingDiffScreenState.Failed(CacWorkingDiffFailureUi.DaemonError),
                viewModel.uiState.value.screen,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.workingdiff.load", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            val devMessage = request.devMessage.orEmpty()
            assertTrue(devMessage.contains(CacConnectionDiagnostic.TRANSPORT_IO.name), "devMessage: $devMessage")
            assertTrue(devMessage.contains(OperationErrorType.HTTP_5XX.name), "devMessage: $devMessage")
            assertFalse(devMessage.contains("500"), "devMessage: $devMessage")
        }

    @Test
    fun unexpectedFailure_reportsExceptionalAndMapsToDaemonError() =
        runTest {
            subscribeUiState()
            seedBinding(CacWorkingDiffFixtures.CLEAN_CHAT_ID, CacWorkingDiffFixtures.CLEAN_SESSION_ID)
            port.throwUnexpected = true
            viewModel.load(CacWorkingDiffFixtures.CLEAN_CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                CacWorkingDiffScreenState.Failed(CacWorkingDiffFailureUi.DaemonError),
                viewModel.uiState.value.screen,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.workingdiff.load", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals("CAC working diff load failed unexpectedly", request.devMessage)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertTrue(request.cause is IllegalStateException)
        }

    @Test
    fun workspaceUnavailable_mapsToWorkspaceFailure() =
        runTest {
            subscribeUiState()
            seedBinding(CacWorkingDiffFixtures.CLEAN_CHAT_ID, CacWorkingDiffFixtures.CLEAN_SESSION_ID)
            port.failure = CacWorkingDiffResult.WorkspaceUnavailable
            viewModel.load(CacWorkingDiffFixtures.CLEAN_CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                CacWorkingDiffScreenState.Failed(CacWorkingDiffFailureUi.WorkspaceUnavailable),
                viewModel.uiState.value.screen,
            )
        }

    @Test
    fun signedOut_doesNotLoadTheDiff() =
        runTest {
            entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            viewModel = workingDiffViewModel(FetchCacWorkingDiffUseCase(port))
            subscribeUiState()
            seedBinding(CacWorkingDiffFixtures.CHAT_ID, CacWorkingDiffFixtures.SESSION_ID)
            viewModel.load(CacWorkingDiffFixtures.CHAT_ID)
            advanceUntilIdle()
            assertEquals(CacAccessUi.Hidden, viewModel.uiState.value.access)
            assertTrue(viewModel.uiState.value.signedOut)
            assertEquals(
                CacWorkingDiffScreenState.Failed(CacWorkingDiffFailureUi.DaemonError),
                viewModel.uiState.value.screen,
            )
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun overlappingLoad_publishesOnlyLatestChat() =
        runTest {
            seedBinding(CacWorkingDiffFixtures.CHAT_ID, CacWorkingDiffFixtures.SESSION_ID)
            seedBinding(CacWorkingDiffFixtures.CLEAN_CHAT_ID, CacWorkingDiffFixtures.CLEAN_SESSION_ID)
            val firstGate = CompletableDeferred<Unit>()
            val delayedPort =
                object : CacWorkingDiffPort {
                    override suspend fun fetchWorkingDiff(sessionId: String): CacWorkingDiffResult<CacWorkingDiff> {
                        if (sessionId == CacWorkingDiffFixtures.SESSION_ID) {
                            firstGate.await()
                        }
                        return port.fetchWorkingDiff(sessionId)
                    }
                }
            viewModel = workingDiffViewModel(FetchCacWorkingDiffUseCase(delayedPort))
            subscribeUiState()
            viewModel.load(CacWorkingDiffFixtures.CHAT_ID)
            runCurrent()
            viewModel.load(CacWorkingDiffFixtures.CLEAN_CHAT_ID)
            advanceUntilIdle()
            val loaded = viewModel.uiState.value.screen as CacWorkingDiffScreenState.Loaded
            assertTrue(loaded.load is CacWorkingDiffLoadUi.Clean)
            firstGate.complete(Unit)
            advanceUntilIdle()
            val stillLatest = viewModel.uiState.value.screen as CacWorkingDiffScreenState.Loaded
            assertTrue(stillLatest.load is CacWorkingDiffLoadUi.Clean)
        }

    private fun workingDiffViewModel(fetchSession: FetchCacWorkingDiffUseCase): CacWorkingDiffViewModel =
        CacWorkingDiffViewModel(
            FetchChatWorkingDiffUseCase(bindingStore, fetchSession, entitlementPort),
            ObserveEntitlementStateUseCase(entitlementPort),
            errorHandler,
            GetChatCacEnvironmentUseCase(bindingStore),
        )

    private fun TestScope.subscribeUiState() {
        backgroundScope.launch { viewModel.uiState.collect { } }
        runCurrent()
    }

    private fun seedBinding(
        chatId: String,
        sessionId: String,
    ) {
        bindingStore.seed(
            CacChatBinding(
                chatId = chatId,
                sessionId = sessionId,
                daemonUrl = "https://daemon.example.com/mcp",
                environment = "stratum",
                project = "enclave",
                status = CacSessionStatus.RUNNING,
            ),
        )
    }
}

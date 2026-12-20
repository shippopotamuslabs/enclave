package com.browntowndev.enclave.feature.chat.workingdiff

import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.application.usecase.cac.FetchCacWorkingDiffUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatWorkingDiffUseCase
import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacWorkingDiffPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffLoadUi
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class CacWorkingDiffViewModelTest {
    private lateinit var port: FakeCacWorkingDiffPort
    private lateinit var bindingStore: FakeCacChatBindingStorePort
    private lateinit var viewModel: CacWorkingDiffViewModel

    @BeforeEach
    fun setup() {
        port = FakeCacWorkingDiffPort()
        bindingStore = FakeCacChatBindingStorePort()
        viewModel =
            CacWorkingDiffViewModel(
                FetchChatWorkingDiffUseCase(bindingStore, FetchCacWorkingDiffUseCase(port)),
            )
    }

    @Test
    fun dirtySession_loadsReadyDiff() =
        runTest {
            seedBinding(CacWorkingDiffFixtures.CHAT_ID, CacWorkingDiffFixtures.SESSION_ID)
            viewModel.load(CacWorkingDiffFixtures.CHAT_ID)
            advanceUntilIdle()
            val loaded = viewModel.uiState.value as CacWorkingDiffScreenState.Loaded
            assertTrue(loaded.load is CacWorkingDiffLoadUi.Ready)
        }

    @Test
    fun cleanSession_loadsCleanState() =
        runTest {
            seedBinding(CacWorkingDiffFixtures.CLEAN_CHAT_ID, CacWorkingDiffFixtures.CLEAN_SESSION_ID)
            viewModel.load(CacWorkingDiffFixtures.CLEAN_CHAT_ID)
            advanceUntilIdle()
            val loaded = viewModel.uiState.value as CacWorkingDiffScreenState.Loaded
            assertTrue(loaded.load is CacWorkingDiffLoadUi.Clean)
        }

    @Test
    fun daemonError_isFailedAndNeverClean() =
        runTest {
            seedBinding(CacWorkingDiffFixtures.CLEAN_CHAT_ID, CacWorkingDiffFixtures.CLEAN_SESSION_ID)
            port.failure = CacWorkingDiffResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
            viewModel.load(CacWorkingDiffFixtures.CLEAN_CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                CacWorkingDiffScreenState.Failed(CacWorkingDiffFailureUi.DaemonError),
                viewModel.uiState.value,
            )
        }

    @Test
    fun workspaceUnavailable_isFailedAndNeverClean() =
        runTest {
            seedBinding(CacWorkingDiffFixtures.CLEAN_CHAT_ID, CacWorkingDiffFixtures.CLEAN_SESSION_ID)
            port.failure = CacWorkingDiffResult.WorkspaceUnavailable
            viewModel.load(CacWorkingDiffFixtures.CLEAN_CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                CacWorkingDiffScreenState.Failed(CacWorkingDiffFailureUi.WorkspaceUnavailable),
                viewModel.uiState.value,
            )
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
            viewModel =
                CacWorkingDiffViewModel(
                    FetchChatWorkingDiffUseCase(bindingStore, FetchCacWorkingDiffUseCase(delayedPort)),
                )
            viewModel.load(CacWorkingDiffFixtures.CHAT_ID)
            runCurrent()
            viewModel.load(CacWorkingDiffFixtures.CLEAN_CHAT_ID)
            advanceUntilIdle()
            val loaded = viewModel.uiState.value as CacWorkingDiffScreenState.Loaded
            assertTrue(loaded.load is CacWorkingDiffLoadUi.Clean)
            firstGate.complete(Unit)
            advanceUntilIdle()
            val stillLatest = viewModel.uiState.value as CacWorkingDiffScreenState.Loaded
            assertTrue(stillLatest.load is CacWorkingDiffLoadUi.Clean)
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

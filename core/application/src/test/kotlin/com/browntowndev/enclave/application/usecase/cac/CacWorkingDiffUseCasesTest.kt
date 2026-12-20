package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacWorkingDiffPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CacWorkingDiffUseCasesTest {
    private val port = FakeCacWorkingDiffPort()
    private val bindingStore = FakeCacChatBindingStorePort()
    private val fetchSession = FetchCacWorkingDiffUseCase(port)
    private val fetchChat = FetchChatWorkingDiffUseCase(bindingStore, fetchSession)

    @Test
    fun `session fetch returns dirty clean and truncated fixtures`() =
        runTest {
            assertEquals(
                CacWorkingDiffResult.Success(CacWorkingDiffFixtures.dirtyDiff),
                fetchSession("  ${CacWorkingDiffFixtures.SESSION_ID}  "),
            )
            assertEquals(
                CacWorkingDiffResult.Success(CacWorkingDiffFixtures.cleanDiff),
                fetchSession(CacWorkingDiffFixtures.CLEAN_SESSION_ID),
            )
            assertEquals(
                CacWorkingDiffResult.Success(CacWorkingDiffFixtures.truncatedDiff),
                fetchSession(CacWorkingDiffFixtures.TRUNCATED_SESSION_ID),
            )
        }

    @Test
    fun `blank session or chat id is InvalidInput`() =
        runTest {
            assertEquals(CacWorkingDiffResult.InvalidInput, fetchSession("   "))
            assertEquals(CacWorkingDiffResult.InvalidInput, fetchChat(""))
        }

    @Test
    fun `unknown session or unbound chat is NotFound`() =
        runTest {
            assertEquals(CacWorkingDiffResult.NotFound, fetchSession("missing-session"))
            assertEquals(CacWorkingDiffResult.NotFound, fetchChat("missing-chat"))
        }

    @Test
    fun `chat fetch uses the bound session id`() =
        runTest {
            bindingStore.seed(
                CacChatBinding(
                    chatId = CacWorkingDiffFixtures.CHAT_ID,
                    sessionId = CacWorkingDiffFixtures.SESSION_ID,
                    daemonUrl = "https://daemon.example.com/mcp",
                    environment = "stratum",
                    project = "enclave",
                    status = CacSessionStatus.RUNNING,
                ),
            )
            assertEquals(
                CacWorkingDiffResult.Success(CacWorkingDiffFixtures.dirtyDiff),
                fetchChat(CacWorkingDiffFixtures.CHAT_ID),
            )
        }

    @Test
    fun `port failures and daemon 409s pass through and are never a clean tree`() =
        runTest {
            port.failWith = CacConnectionDiagnostic.UNAUTHORIZED
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                fetchSession(CacWorkingDiffFixtures.CLEAN_SESSION_ID),
            )
            port.failWith = null
            port.workspaceUnavailable = true
            assertEquals(
                CacWorkingDiffResult.WorkspaceUnavailable,
                fetchSession(CacWorkingDiffFixtures.CLEAN_SESSION_ID),
            )
            port.workspaceUnavailable = false
            port.noGitBaseline = true
            assertEquals(
                CacWorkingDiffResult.NoGitBaseline,
                fetchSession(CacWorkingDiffFixtures.CLEAN_SESSION_ID),
            )
        }
}

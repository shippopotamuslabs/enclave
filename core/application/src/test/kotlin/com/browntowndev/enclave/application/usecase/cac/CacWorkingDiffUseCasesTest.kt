package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacWorkingDiffPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CacWorkingDiffUseCasesTest {
    private val port = FakeCacWorkingDiffPort()
    private val bindingStore = FakeCacChatBindingStorePort()
    private val fetchSession = FetchCacWorkingDiffUseCase(port)
    private val entitlementPort = FakeEntitlementPort(EntitlementState.Entitled())
    private val fetchChat = FetchChatWorkingDiffUseCase(bindingStore, fetchSession, entitlementPort)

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
            port.failure = CacWorkingDiffResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                fetchSession(CacWorkingDiffFixtures.CLEAN_SESSION_ID),
            )
            port.failure = CacWorkingDiffResult.WorkspaceUnavailable
            assertEquals(
                CacWorkingDiffResult.WorkspaceUnavailable,
                fetchSession(CacWorkingDiffFixtures.CLEAN_SESSION_ID),
            )
            port.failure = CacWorkingDiffResult.NoGitBaseline
            assertEquals(
                CacWorkingDiffResult.NoGitBaseline,
                fetchSession(CacWorkingDiffFixtures.CLEAN_SESSION_ID),
            )
        }

    @Test
    fun `signed-out and unentitled chat fetches do not read the session`() =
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
            entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED),
                fetchChat(CacWorkingDiffFixtures.CHAT_ID),
            )
            entitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED),
                fetchChat(CacWorkingDiffFixtures.CHAT_ID),
            )
        }

    @Test
    fun `session gone is NotFound and a thrown invariant is Failure`() =
        runTest {
            val gone =
                FetchCacWorkingDiffUseCase(
                    object : CacWorkingDiffPort {
                        override suspend fun fetchWorkingDiff(sessionId: String): CacWorkingDiffResult<CacWorkingDiff> =
                            throw CacRemoteException.SessionGone(sessionId)
                    },
                )
            assertEquals(CacWorkingDiffResult.NotFound, gone(CacWorkingDiffFixtures.SESSION_ID))
            val malformed =
                FetchCacWorkingDiffUseCase(
                    object : CacWorkingDiffPort {
                        override suspend fun fetchWorkingDiff(sessionId: String): CacWorkingDiffResult<CacWorkingDiff> =
                            throw IllegalArgumentException("clean mismatch")
                    },
                )
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO),
                malformed(CacWorkingDiffFixtures.SESSION_ID),
            )
        }
}

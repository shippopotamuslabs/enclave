package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.util.SystemClock

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.application.services.cac.CacSessionLifecycleService
import com.browntowndev.enclave.core.testing.FakeCacPendingStopSchedulerPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacReattachOutcome
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Acceptance coverage for ENC-388 against a stub daemon: the real
 * CacSessionPortImpl + CacMcpClient over the scripted OkHttp interceptor.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("CacSessionLifecycleManager over stub daemon")
class CacLifecycleStubDaemonTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: CacChatBindingDao
    private lateinit var server: StubCacServer
    private lateinit var settingsPort: FakeSettingsPort
    private lateinit var credentialPort: FakeCacCredentialPort
    private lateinit var manager: CacSessionLifecycleService
    private lateinit var store: CacChatBindingStore

    @BeforeEach
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database =
            Room
                .inMemoryDatabaseBuilder(context, EnclaveDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = database.cacChatBindingDao()
        server = StubCacServer()
        settingsPort = FakeSettingsPort()
        settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = "https://daemon.example.com")))
        credentialPort = FakeCacCredentialPort()
        val sessionPort =
            CacSessionPortImpl(
                CacMcpClient(server.okHttpClient),
                CacEndpointResolver(
                    settingsPort,
                    credentialPort,
                    FirebaseIdTokenProvider { null },
                    CacGatewayUrlProvider { null },
                ),
            )
        store = CacChatBindingStore(dao)
        manager =
            CacSessionLifecycleService(
                sessionPort,
                store,
                FakeCacEffectiveEndpointPort(endpointUrl = "https://daemon.example.com/mcp"),
                FakeCacPendingStopSchedulerPort(),
                clock = SystemClock(),
            )
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    private suspend fun seedBinding() {
        credentialPort.saveCacMcpPassword(CAC_TEST_PASSWORD)
        store.upsert(
            CacChatBinding(
                chatId = "chat-1",
                sessionId = "session-1",
                daemonUrl = "https://daemon.example.com/mcp",
                environment = "default",
                project = "default",
                status = CacSessionStatus.RUNNING,
                createdAtEpochMs = 100L,
                updatedAtEpochMs = 100L,
            ),
        )
    }

    @Test
    fun `reattach restores folded state from the stub daemon`() =
        runTest {
            seedBinding()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(requestId = 2, text = FOLDED_STATE_JSON)

            val outcome = manager.reattach("chat-1")

            val active = outcome as CacReattachOutcome.Active
            assertEquals(CacSessionStatus.WAITING, active.state.status)
            assertEquals("stratum", active.state.environment)
            assertEquals("cac-live-test", active.state.project)
            assertEquals("Ship to prod?", active.state.waiting?.question)
            assertEquals(3, server.requests.size)
            assertTrue(server.requests[0].body.contains("initialize"))
            assertTrue(server.requests[2].body.contains("session.get_state"))
            assertTrue(server.requests[2].body.contains("session_id") && server.requests[2].body.contains("session-1"))
            assertEquals("Bearer " + CAC_TEST_PASSWORD, server.requests[2].authorization)
            val stored = dao.getByChatId("chat-1")!!
            assertEquals("WAITING", stored.status)
            assertEquals("stratum", stored.environment)
            assertEquals("cac-live-test", stored.project)
        }

    @Test
    fun `onChatDeleted issues session stop to the stub daemon and removes the binding`() =
        runTest {
            seedBinding()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(requestId = 2, text = "{}")

            manager.onChatDeleted("chat-1")

            assertEquals(3, server.requests.size)
            assertTrue(server.requests[2].body.contains("session.stop"))
            assertTrue(server.requests[2].body.contains("session_id") && server.requests[2].body.contains("session-1"))
            assertNull(dao.getByChatId("chat-1"))
        }

    private companion object {
        val FOLDED_STATE_JSON =
            """
            {
              "tenant_id": "tenant-1",
              "session_id": "session-1",
              "kind": "run",
              "status": "waiting",
              "environment": "stratum",
              "project": "cac-live-test",
              "provider": "sprites",
              "created_at": "2026-01-01T00:00:00.000Z",
              "last_activity_at": "2026-01-01T00:03:00.000Z",
              "todos": [
                { "text": "Build", "status": "in_progress" },
                { "text": "Test", "status": "pending" }
              ],
              "processes": [],
              "waiting": { "question": "Ship to prod?", "since": "2026-01-01T00:02:30.000Z" },
              "completion": null,
              "failure": null
            }
            """.trimIndent()
    }
}

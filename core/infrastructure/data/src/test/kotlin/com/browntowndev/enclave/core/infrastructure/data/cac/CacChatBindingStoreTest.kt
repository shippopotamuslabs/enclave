package com.browntowndev.enclave.core.infrastructure.data.cac

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import kotlinx.coroutines.flow.first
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

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("CacChatBindingStore")
class CacChatBindingStoreTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: CacChatBindingDao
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
        store = CacChatBindingStore(dao)
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    private fun binding(
        chatId: String = "chat-1",
        status: CacSessionStatus = CacSessionStatus.RUNNING,
        pendingStop: Boolean = false,
        workdir: String = "",
    ): CacChatBinding =
        CacChatBinding(
            chatId = chatId,
            sessionId = "session-1",
            daemonUrl = "https://daemon.example.com/mcp",
            environment = "stratum",
            project = "enclave",
            status = status,
            createdAtEpochMs = 100L,
            updatedAtEpochMs = 100L,
            pendingStop = pendingStop,
            workdir = workdir,
        )

    @Test
    fun `upsert then get round-trips including pending stop`() =
        runTest {
            store.upsert(binding(pendingStop = true))

            val loaded = store.get("chat-1")

            assertEquals(binding(pendingStop = true), loaded)
            assertEquals(true, loaded!!.pendingStop)
        }

    @Test
    fun `upsert then get round-trips workdir`() =
        runTest {
            store.upsert(binding(workdir = "/workspace/proj"))

            assertEquals(binding(workdir = "/workspace/proj"), store.get("chat-1"))
        }

    @Test
    fun `upsert then get round-trips the living document edit context`() =
        runTest {
            val expected =
                binding().copy(
                    livingDocumentEditContext =
                        LivingDocumentEditContext(
                            replacesItemId = "item-9",
                            currentStateJson = """{"done":true}""",
                            schemaJson = """{"version":1,"keys":{}}""",
                            title = "Living Budget",
                        ),
                )
            store.upsert(expected)

            assertEquals(expected, store.get("chat-1"))
            assertEquals("Living Budget", store.get("chat-1")!!.livingDocumentEditContext!!.title)
        }

    @Test
    fun `observe emits null then the binding`() =
        runTest {
            assertNull(store.observe("chat-1").first())

            store.upsert(binding())

            assertEquals(binding(), store.observe("chat-1").first())
        }

    @Test
    fun `markPendingStop sets the tombstone with request timestamp`() =
        runTest {
            store.upsert(binding())

            store.markPendingStop("chat-1", requestedAtEpochMs = 300L)

            val stored = store.get("chat-1")!!
            assertTrue(stored.pendingStop)
            assertEquals(300L, dao.getByChatId("chat-1")!!.stopRequestedAt)
        }

    @Test
    fun `upsert preserves stop requested at while tombstoned and clears it after`() =
        runTest {
            store.upsert(binding())
            store.markPendingStop("chat-1", requestedAtEpochMs = 300L)

            store.upsert(binding(pendingStop = true))
            assertEquals(300L, dao.getByChatId("chat-1")!!.stopRequestedAt)

            store.upsert(binding(pendingStop = false))
            assertNull(dao.getByChatId("chat-1")!!.stopRequestedAt)
        }

    @Test
    fun `listAll and delete reflect stored bindings`() =
        runTest {
            store.upsert(binding("chat-1"))
            store.upsert(binding("chat-2"))

            assertEquals(setOf("chat-1", "chat-2"), store.listAll().map { it.chatId }.toSet())

            store.delete("chat-1")

            assertNull(store.get("chat-1"))
            assertEquals(listOf("chat-2"), store.listAll().map { it.chatId })
        }
}

package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
@DisplayName("CacChatBindingDao")
class CacChatBindingDaoTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: CacChatBindingDao

    @BeforeEach
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(FILE_NAME)
        database = newDatabase()
        dao = database.cacChatBindingDao()
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    private fun newDatabase(): EnclaveDatabase {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return Room
            .databaseBuilder(context, EnclaveDatabase::class.java, FILE_NAME)
            .allowMainThreadQueries()
            .build()
    }

    private fun entity(chatId: String = "chat-1"): CacChatBindingEntity =
        CacChatBindingEntity(
            chatId = chatId,
            sessionId = "session-1",
            daemonUrl = "https://daemon.example.com/mcp",
            environment = "stratum",
            project = "enclave",
            status = "RUNNING",
            createdAt = 100L,
            updatedAt = 100L,
        )

    @Test
    fun `upsert then getByChatId round-trips the binding`() =
        runTest {
            dao.upsert(entity())

            val loaded = dao.getByChatId("chat-1")

            assertEquals(entity(), loaded)
        }

    @Test
    fun `observeByChatId emits null then the inserted binding`() =
        runTest {
            val observed = dao.observeByChatId("chat-1")

            assertNull(observed.first())

            dao.upsert(entity())

            assertEquals(entity(), observed.first())
        }

    @Test
    fun `upsert replaces an existing binding`() =
        runTest {
            dao.upsert(entity())

            dao.upsert(entity().copy(status = "DONE", updatedAt = 200L))

            val loaded = dao.getByChatId("chat-1")!!
            assertEquals("DONE", loaded.status)
            assertEquals(200L, loaded.updatedAt)
            assertEquals(100L, loaded.createdAt)
            assertEquals("session-1", loaded.sessionId)
            assertEquals(1, dao.getAll().size)
        }

    @Test
    fun `markPendingStop tombstones and getPendingStops returns only pending rows`() =
        runTest {
            dao.upsert(entity("chat-1"))
            dao.upsert(entity("chat-2"))

            dao.markPendingStop(chatId = "chat-1", requestedAt = 300L, updatedAt = 300L)

            val pending = dao.getPendingStops()
            assertEquals(listOf("chat-1"), pending.map { it.chatId })
            assertTrue(pending.single().pendingStop)
            assertEquals(300L, pending.single().stopRequestedAt)
            assertEquals(false, dao.getByChatId("chat-2")!!.pendingStop)
        }

    @Test
    fun `binding survives database close and reopen (process death)`() =
        runTest {
            dao.upsert(entity())
            dao.markPendingStop(chatId = "chat-1", requestedAt = 300L, updatedAt = 300L)
            database.close()

            val reopened = newDatabase()
            try {
                val loaded = reopened.cacChatBindingDao().getByChatId("chat-1")

                assertEquals(entity().copy(pendingStop = true, stopRequestedAt = 300L, updatedAt = 300L), loaded)
            } finally {
                reopened.close()
            }
            database = newDatabase()
            dao = database.cacChatBindingDao()
        }

    @Test
    fun `deleteByChatId removes the row`() =
        runTest {
            dao.upsert(entity())

            val deleted = dao.deleteByChatId("chat-1")

            assertEquals(1, deleted)
            assertNull(dao.getByChatId("chat-1"))
        }

    private companion object {
        const val FILE_NAME = "cac-chat-binding-dao-test.db"
    }
}

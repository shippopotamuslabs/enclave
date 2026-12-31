package com.browntowndev.enclave.core.infrastructure.data.local

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class ServerContentHashDaoTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var dao: ServerContentHashDao

    @BeforeEach
    fun setup() {
        dao = currentInMemoryEnclaveDatabase().serverContentHashDao()
    }

    private fun hashRow(
        collectionPath: String = "documents",
        entityId: String = "doc-1",
        field: String = "json",
        hash: String = "hash-1",
    ) = ServerContentHashEntity(collectionPath, entityId, field, hash)

    @Test
    @DisplayName("SCN-HASH-DAO-001")
    fun scnHashDao001_upsertThenGetHashRoundTrips() =
        runTest {
            dao.upsert(hashRow())

            assertEquals("hash-1", dao.getHash("documents", "doc-1", "json"))
            assertEquals(listOf(hashRow()), dao.getHashes("documents", "doc-1"))
        }

    @Test
    @DisplayName("SCN-HASH-DAO-002")
    fun scnHashDao002_upsertReplacesExistingHashForTarget() =
        runTest {
            dao.upsert(hashRow(hash = "hash-1"))
            dao.upsert(hashRow(hash = "hash-2"))

            assertEquals("hash-2", dao.getHash("documents", "doc-1", "json"))
            assertEquals(1, dao.getHashes("documents", "doc-1").size)
        }

    @Test
    @DisplayName("SCN-HASH-DAO-003")
    fun scnHashDao003_missingTargetReturnsNullAndDeletesReportZero() =
        runTest {
            assertNull(dao.getHash("documents", "doc-1", "json"))
            assertEquals(0, dao.deleteByTarget("documents", "doc-1", "json"))
            assertEquals(0, dao.deleteByEntity("documents", "doc-1"))
        }

    @Test
    @DisplayName("SCN-HASH-DAO-004")
    fun scnHashDao004_deleteByTargetKeepsSiblingFields() =
        runTest {
            dao.upsert(hashRow(field = "json", hash = "hash-json"))
            dao.upsert(hashRow(field = "title", hash = "hash-title"))

            assertEquals(1, dao.deleteByTarget("documents", "doc-1", "json"))

            assertNull(dao.getHash("documents", "doc-1", "json"))
            assertEquals("hash-title", dao.getHash("documents", "doc-1", "title"))
        }

    @Test
    @DisplayName("SCN-HASH-DAO-005")
    fun scnHashDao005_deleteByEntityRemovesOnlyThatEntity() =
        runTest {
            dao.upsert(hashRow())
            dao.upsert(hashRow(entityId = "doc-2"))

            assertEquals(1, dao.deleteByEntity("documents", "doc-1"))

            assertNull(dao.getHash("documents", "doc-1", "json"))
            assertEquals("hash-1", dao.getHash("documents", "doc-2", "json"))
        }
}

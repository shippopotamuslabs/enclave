package com.browntowndev.enclave.core.infrastructure.data.local

import android.database.SQLException
import androidx.room.useWriterConnection
import com.browntowndev.enclave.domain.model.config.UtilityModelId
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class UtilityModelsDaoTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: UtilityModelsDao

    @BeforeEach
    fun setup() {
        database =
            currentInMemoryEnclaveDatabase()
        dao = database.utilityModelsDao()
    }

    private fun whisperEntity(id: String = "util-1") =
        UtilityModelEntity(
            id = UtilityModelId(id),
            utilityType = UtilityType.WHISPER,
            modelFileFormat = ModelFileFormat.BIN,
            huggingFaceModelName = "ggerganov/whisper.cpp",
            remoteFilename = "ggml-base.en.bin",
            localFilename = "ggml-base.en.bin",
            sha256 = "whisper-sha",
            sizeInBytes = 4L,
            pendingSync = 0,
            deleted = false,
        )

    @Test
    @DisplayName("SCN-DAO-001")
    fun scnDao001_uniqueUtilityTypePreventsDuplicateActiveTypes() =
        runTest {
            dao.upsert(whisperEntity("aaaa-bbbb"))

            // Bundled driver surfaces the unique failure as SQLException;
            // Room's Android wrapper discards the message on plain JVM (ENC-460).
            assertThrows<SQLException> {
                insertUtilityRowRaw(
                    id = "cccc-dddd",
                    utilityType = UtilityType.WHISPER.apiValue,
                    sha256 = "other-sha",
                )
            }

            assertEquals(1, dao.getAll().size)
        }

    @Test
    @DisplayName("SCN-DAO-002")
    fun scnDao002_softDeleteSetsDeletedAndPendingSync() =
        runTest {
            dao.upsert(whisperEntity("util-1"))

            dao.softDeleteById(UtilityModelId("util-1"))

            val row = dao.getById(UtilityModelId("util-1"))
            assertNull(row)
            database.useWriterConnection { connection ->
                connection.usePrepared(
                    "SELECT deleted, pending_sync FROM utility_models WHERE id = 'util-1'",
                ) { statement ->
                    assertTrue(statement.step())
                    assertEquals(1L, statement.getLong(0))
                    assertEquals(1L, statement.getLong(1))
                }
            }
            assertNull(dao.getByUtilityType(UtilityType.WHISPER))
        }

    @Test
    @DisplayName("SCN-DOMAIN-002")
    fun scnDomain002_duplicateUtilityTypeConstraintLeavesSingleRow() =
        runTest {
            dao.upsert(whisperEntity("aaaa-bbbb"))

            assertThrows<SQLException> {
                insertUtilityRowRaw(
                    id = "new-id",
                    utilityType = UtilityType.WHISPER.apiValue,
                    sha256 = "other-sha",
                )
            }

            assertEquals(1, dao.getAll().size)
        }

    @Test
    @DisplayName("SCN-DAO-003")
    fun scnDao003_claimPendingAndMarkSyncedMatchLocalModelsSemantics() =
        runTest {
            dao.upsert(whisperEntity("sync-id").copy(pendingSync = 1))

            dao.claimPending()
            val claimed = dao.getClaimedForSync().single()
            assertEquals(2, claimed.pendingSync)

            dao.markSynced(listOf(claimed.id))
            val synced = dao.getById(claimed.id)
            assertEquals(0, synced?.pendingSync)
        }

    private suspend fun insertUtilityRowRaw(
        id: String,
        utilityType: String,
        sha256: String,
    ) {
        database.useWriterConnection { connection ->
            connection.usePrepared(
                """
                INSERT INTO utility_models (
                    id, utility_type, model_file_format, huggingface_model_name,
                    remote_filename, local_filename, sha256, size_in_bytes,
                    updated_at, pending_sync, deleted
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ) { statement ->
                statement.bindText(1, id)
                statement.bindText(2, utilityType)
                statement.bindText(3, ModelFileFormat.BIN.name)
                statement.bindText(4, "ggerganov/whisper.cpp")
                statement.bindText(5, "ggml-base.en.bin")
                statement.bindText(6, "ggml-base.en.bin")
                statement.bindText(7, sha256)
                statement.bindLong(8, 4L)
                statement.bindLong(9, System.currentTimeMillis())
                statement.bindLong(10, 0L)
                statement.bindLong(11, 0L)
                statement.step()
            }
        }
    }
}

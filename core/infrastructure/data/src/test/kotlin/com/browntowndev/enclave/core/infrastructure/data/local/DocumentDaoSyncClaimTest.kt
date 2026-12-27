package com.browntowndev.enclave.core.infrastructure.data.local

import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.Date
import java.util.UUID

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class DocumentDaoSyncClaimTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private lateinit var libraryItemDao: LibraryItemDao
    private lateinit var libraryItemMutationDao: LibraryItemMutationDao
    private lateinit var libraryItemSyncDao: LibraryItemSyncDao

    @BeforeEach
    fun setup() {
        database = currentInMemoryEnclaveDatabase()
        libraryItemDao = database.libraryItemDao()
        libraryItemMutationDao = database.libraryItemMutationDao()
        libraryItemSyncDao = database.libraryItemSyncDao()
    }

    private suspend fun insertPendingDocument(): String {
        val chatId = ChatId(UUID.randomUUID().toString())
        val messageId = MessageId(UUID.randomUUID().toString())
        database.chatDao().upsert(ChatEntity(chatId, "Chat", Date(), Date(), false))
        database.messageDao().upsert(
            MessageEntity(id = messageId, chatId = chatId, content = "C", role = Role.USER),
        )
        val documentId = "doc-1"
        libraryItemDao.insertItem(
            LibraryItemEntity(
                id = documentId,
                title = "Doc",
                mimeType = "text/plain",
                segment = "DOCUMENTS",
                sourceKind = "DOCGEN",
                messageId = messageId,
                documentJson = "{}",
                targetFormat = MimeType.PLAIN_TEXT,
                pendingSync = 1,
            ),
        )
        return documentId
    }

    @Test
    fun `markSynced clears an unedited claimed document`() =
        runTest {
            val documentId = insertPendingDocument()

            libraryItemSyncDao.claimPendingBySegmentAndSource("DOCUMENTS", "DOCGEN")
            libraryItemSyncDao.markSynced(listOf(documentId))

            assertEquals(0, libraryItemDao.getItemById(documentId)?.pendingSync)
        }

    @Test
    fun `format edit during upload stays pending after older upload acknowledges`() =
        runTest {
            val documentId = insertPendingDocument()

            // Claim for upload, then a newer edit lands while the upload is in flight.
            libraryItemSyncDao.claimPendingBySegmentAndSource("DOCUMENTS", "DOCGEN")
            libraryItemMutationDao.updateTargetFormat(documentId, MimeType.PDF, MimeType.PDF.value)

            // Acknowledging the older upload must not clear the newer edit.
            libraryItemSyncDao.markSynced(listOf(documentId))

            val after = libraryItemDao.getItemById(documentId)
            assertNotNull(after)
            assertEquals(1, after?.pendingSync)
            assertEquals(MimeType.PDF, after?.targetFormat)

            // The next pass claims and uploads the newest version, then clears.
            libraryItemSyncDao.claimPendingBySegmentAndSource("DOCUMENTS", "DOCGEN")
            assertEquals(
                listOf(documentId),
                libraryItemSyncDao.getClaimedForSyncBySegmentAndSource("DOCUMENTS", "DOCGEN").map { it.id },
            )
            libraryItemSyncDao.markSynced(listOf(documentId))
            assertEquals(0, libraryItemDao.getItemById(documentId)?.pendingSync)
        }

    @Test
    fun `delete during upload stays pending after older upload acknowledges`() =
        runTest {
            val documentId = insertPendingDocument()

            libraryItemSyncDao.claimPendingBySegmentAndSource("DOCUMENTS", "DOCGEN")
            libraryItemMutationDao.softDeleteByIds(listOf(documentId))

            libraryItemSyncDao.markSynced(listOf(documentId))

            // Deleted row is filtered from getItemById; it must remain claimable
            // so the deletion is uploaded by a later pass.
            libraryItemSyncDao.claimPendingBySegmentAndSource("DOCUMENTS", "DOCGEN")
            assertEquals(
                listOf(documentId),
                libraryItemSyncDao.getClaimedForSyncBySegmentAndSource("DOCUMENTS", "DOCGEN").map { it.id },
            )
        }
}

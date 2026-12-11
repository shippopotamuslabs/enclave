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
    private lateinit var documentDao: DocumentDao

    @BeforeEach
    fun setup() {
        database = currentInMemoryEnclaveDatabase()
        documentDao = database.documentDao()
    }

    private suspend fun insertPendingDocument(): String {
        val chatId = ChatId(UUID.randomUUID().toString())
        val messageId = MessageId(UUID.randomUUID().toString())
        database.chatDao().upsert(ChatEntity(chatId, "Chat", Date(), Date(), false))
        database.messageDao().upsert(
            MessageEntity(id = messageId, chatId = chatId, content = "C", role = Role.USER),
        )
        val documentId = "doc-1"
        documentDao.insertDocument(
            DocumentEntity(
                id = documentId,
                messageId = messageId,
                json = "{}",
                title = "Doc",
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

            documentDao.claimPending()
            documentDao.markSynced(listOf(documentId))

            assertEquals(0, documentDao.getDocumentById(documentId)?.pendingSync)
        }

    @Test
    fun `format edit during upload stays pending after older upload acknowledges`() =
        runTest {
            val documentId = insertPendingDocument()

            // Claim for upload, then a newer edit lands while the upload is in flight.
            documentDao.claimPending()
            documentDao.updateTargetFormat(documentId, MimeType.PDF)

            // Acknowledging the older upload must not clear the newer edit.
            documentDao.markSynced(listOf(documentId))

            val after = documentDao.getDocumentById(documentId)
            assertNotNull(after)
            assertEquals(1, after?.pendingSync)
            assertEquals(MimeType.PDF, after?.targetFormat)

            // The next pass claims and uploads the newest version, then clears.
            documentDao.claimPending()
            assertEquals(listOf(documentId), documentDao.getClaimedForSync().map { it.id })
            documentDao.markSynced(listOf(documentId))
            assertEquals(0, documentDao.getDocumentById(documentId)?.pendingSync)
        }

    @Test
    fun `delete during upload stays pending after older upload acknowledges`() =
        runTest {
            val documentId = insertPendingDocument()

            documentDao.claimPending()
            documentDao.deleteDocument(documentId)

            documentDao.markSynced(listOf(documentId))

            // Deleted row is filtered from getDocumentById; it must remain claimable
            // so the deletion is uploaded by a later pass.
            documentDao.claimPending()
            assertEquals(
                listOf(documentId),
                documentDao.getClaimedForSync().map { it.id },
            )
        }
}

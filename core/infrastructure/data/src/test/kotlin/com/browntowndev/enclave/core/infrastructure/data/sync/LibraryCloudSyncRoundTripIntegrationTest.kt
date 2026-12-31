@file:Suppress("ForbiddenMockKInTests")

// MockK used only for FirebaseFirestore DocumentSnapshot, which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.application.usecase.sync.DownloadLibraryBlobsFromCloudUseCase
import com.browntowndev.enclave.application.usecase.sync.SyncLibraryBlobsToCloudUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDaoPersist
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers.DocumentSyncHandler
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testEmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.repository.CleanupRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.RecordingCloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.repository.testApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.repository.testSensitiveSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeCloudStoragePort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@Tag("slow")
class LibraryCloudSyncRoundTripIntegrationTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var context: Context
    private lateinit var database: EnclaveDatabase
    private val localEncryption = FakeLocalDataEncryptionService()
    private val crypto = RealAesGcmCryptoManager()
    private val cloudStorage = FakeCloudStoragePort("bucket-rt")
    private val userContent = FakeUserContentPort()

    private fun ownerFor(uid: String) =
        LocalDataOwner(FakeSettingsPort(initial = SettingsData(localDataOwnerUid = uid)))
    private val mediaStore by lazy { EncryptedMediaFileStore(crypto) }
    private val healer by lazy { testSensitiveSelfHealer(localEncryption) }

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = currentInMemoryEnclaveDatabase()
        File(context.filesDir, LIBRARY_FILES_DIR).deleteRecursively()
        File(context.filesDir, LIBRARY_PREVIEWS_DIR).deleteRecursively()
    }

    @Test
    fun `docgen pdf and cac html with previews round trip across real SQLite wipe and restore as ciphertext`() =
        runTest {
            val sourceDir = Files.createTempDirectory("enc1087_src").toFile()
            val pdfPlain = "%PDF-1.7 Secret quarterly report".toByteArray()
            val pdfPreview = "PNG-PDF-PAGE-1-PREVIEW".toByteArray()
            val htmlPlain = "<!doctype html><html><body>Living doc state</body></html>".toByteArray()
            val htmlPreview = "PNG-HTML-SNAPSHOT".toByteArray()

            val pdfFile = File(sourceDir, "report.pdf").also { mediaStore.writeEncryptedOrThrow(it, pdfPlain) }
            val pdfPrevFile = File(sourceDir, "report.png").also { mediaStore.writeEncryptedOrThrow(it, pdfPreview) }
            val htmlFile = File(sourceDir, "app.html").also { mediaStore.writeEncryptedOrThrow(it, htmlPlain) }
            val htmlPrevFile = File(sourceDir, "app.png").also { mediaStore.writeEncryptedOrThrow(it, htmlPreview) }

            seedChatAndMessage(database)
            database.libraryItemDao().insertItem(
                SensitiveEntityFieldEncryptors.encrypt(
                    LibraryItemEntity(
                        id = "doc-pdf-1",
                        title = "Quarterly Report",
                        mimeType = "application/pdf",
                        sizeBytes = pdfPlain.size.toLong(),
                        segment = "DOCUMENTS",
                        sourceKind = "DOCGEN",
                        chatId = ChatId("chat-1"),
                        messageId = MessageId("msg-1"),
                        documentJson = """{"title":"Q4"}""",
                        syncStatus = "PENDING_UPLOAD",
                        localUri = "file://${pdfFile.absolutePath}",
                        previewUri = "file://${pdfPrevFile.absolutePath}",
                        updatedAt = 100L,
                    ),
                    healer,
                ),
            )
            database.libraryItemDao().insertItem(
                SensitiveEntityFieldEncryptors.encrypt(
                    LibraryItemEntity(
                        id = "cac-html-1",
                        title = "Budget Planner",
                        mimeType = "text/html",
                        sizeBytes = htmlPlain.size.toLong(),
                        segment = "DOCUMENTS",
                        sourceKind = "CAC",
                        sessionId = "sess-42",
                        isInteractiveHtml = true,
                        syncStatus = "PENDING_UPLOAD",
                        localUri = "file://${htmlFile.absolutePath}",
                        previewUri = "file://${htmlPrevFile.absolutePath}",
                        updatedAt = 200L,
                    ),
                    healer,
                ),
            )

            val adapter = LibraryBlobUploadSyncAdapter(context, database.libraryItemSyncDao(), mediaStore, healer)
            val uploadOutcome =
                SyncLibraryBlobsToCloudUseCase(adapter, cloudStorage, crypto, userContent, ownerFor("uid-rt")) { "uid-rt" }("uid-rt")
            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), uploadOutcome)

            // ENC-1388: nothing lands in Firebase Storage; the remote-url slots hold
            // chunk manifests whose envelopes never contain plaintext.
            assertTrue(cloudStorage.objects.isEmpty())
            val uploadedPdf =
                SensitiveEntityFieldEncryptors.decrypt(
                    requireNotNull(database.libraryItemDao().getItemById("doc-pdf-1")),
                    healer,
                    null,
                )
            assertTrue(uploadedPdf.remoteUrl!!.startsWith("blobmanifest:v2|library-blob-doc-pdf-1|"))
            assertTrue(uploadedPdf.remotePreviewUrl!!.startsWith("blobmanifest:v2|library-preview-doc-pdf-1|"))
            assertFalse(uploadedPdf.remoteUrl!!.contains("Secret quarterly report"))

            // Export Firestore metadata directly from real SQLite Room rows.
            val ctx =
                testSyncContext(
                    daos =
                        testFirestoreSyncDaos(
                            messageDao =
                                MessageDao(
                                    database.messageQueryDao(),
                                    database.messageCommandDao(),
                                    database.messageSyncCommandDao(),
                                    MessageDaoPersist(database, database.messageCommandDao(), database.messageSyncCommandDao()),
                                ),
                            libraryItemDao = database.libraryItemDao(),
                            libraryItemSyncDao = database.libraryItemSyncDao(),
                            libraryFolderDao = database.libraryFolderDao(),
                        ),
                    localEncryption = localEncryption,
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                )
            val handler = DocumentSyncHandler(ctx)
            val exportedPdf = requireNotNull(database.libraryItemDao().getItemById("doc-pdf-1")) { "Missing doc-pdf-1 in SQLite" }
            val exportedHtml = requireNotNull(database.libraryItemDao().getItemById("cac-html-1")) { "Missing cac-html-1 in SQLite" }
            val docPayload = handler.toFirestore(exportedPdf)
            val cacPayload = handler.toFirestore(exportedHtml)

            // Wipe SQLite Room database & local source files.
            database.cleanupDao().clearUserData()
            sourceDir.deleteRecursively()
            seedChatAndMessage(database)

            // Replay Firestore docs onto wiped real SQLite Room database.
            listOf("doc-pdf-1" to docPayload, "cac-html-1" to cacPayload).forEach { (id, payload) ->
                val snap = snapshotFor("documents", id, payload)
                val decoded = requireNotNull(handler.fromFirestore(snap)) { "Failed to decode $id" }
                assertEquals(UpsertLocalOutcome.Applied, handler.upsertLocal(decoded, snap, overwrite = false))
            }

            // Download & decrypt onto Device B via real SQLite Room DAOs.
            val downloadAdapter =
                LibraryBlobDownloadSyncAdapter(context, database.libraryItemDao(), database.libraryItemSyncDao(), mediaStore, healer)
            val downloadOutcome =
                DownloadLibraryBlobsFromCloudUseCase(downloadAdapter, cloudStorage, crypto, userContent) { "uid-rt" }("uid-rt")
            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed(emptyList()), downloadOutcome)

            val restoredPdfRaw = requireNotNull(database.libraryItemDao().getItemById("doc-pdf-1")) { "Missing restored doc-pdf-1" }
            val restoredHtmlRaw = requireNotNull(database.libraryItemDao().getItemById("cac-html-1")) { "Missing restored cac-html-1" }
            val restoredPdf = SensitiveEntityFieldEncryptors.decrypt(restoredPdfRaw, healer, null)
            val restoredHtml = SensitiveEntityFieldEncryptors.decrypt(restoredHtmlRaw, healer, null)
            assertEquals(0, restoredPdf.pendingSync)
            assertEquals(0, restoredHtml.pendingSync)

            val pdfRestoredFile = File(restoredPdf.localUri.removePrefix("file://"))
            val pdfRestoredPrev = File(requireNotNull(restoredPdf.previewUri) { "Missing restored PDF previewUri" }.removePrefix("file://"))
            val htmlRestoredFile = File(restoredHtml.localUri.removePrefix("file://"))
            val htmlRestoredPrev = File(requireNotNull(restoredHtml.previewUri) { "Missing restored HTML previewUri" }.removePrefix("file://"))
            assertTrue(pdfRestoredFile.name.endsWith(".pdf"))
            assertTrue(htmlRestoredFile.name.endsWith(".html"))
            assertTrue(EncryptedMediaFileFormat.isEncrypted(pdfRestoredFile.readBytes()))
            assertTrue(EncryptedMediaFileFormat.isEncrypted(htmlRestoredFile.readBytes()))
            assertArrayEquals(pdfPlain, mediaStore.readDecryptedOrNull(pdfRestoredFile))
            assertArrayEquals(pdfPreview, mediaStore.readDecryptedOrNull(pdfRestoredPrev))
            assertArrayEquals(htmlPlain, mediaStore.readDecryptedOrNull(htmlRestoredFile))
            assertArrayEquals(htmlPreview, mediaStore.readDecryptedOrNull(htmlRestoredPrev))
        }

    @Test
    fun `soft-deleting uploaded document purges primary and preview blobs from cloud storage`() =
        runTest {
            cloudStorage.objects["users/uid-del/library/doc-x"] = byteArrayOf(1, 2)
            cloudStorage.objects["users/uid-del/library/doc-x/preview"] = byteArrayOf(3, 4)
            database.libraryItemDao().insertItem(
                SensitiveEntityFieldEncryptors.encrypt(
                    LibraryItemEntity(
                        id = "doc-x",
                        title = "Delete Me",
                        mimeType = "application/pdf",
                        segment = "DOCUMENTS",
                        sourceKind = "CAC",
                        syncStatus = "UPLOADED",
                        remoteUrl = "https://storage.test/users/uid-del/library/doc-x",
                        remotePreviewUrl = "https://storage.test/users/uid-del/library/doc-x/preview",
                        deleted = true,
                        pendingSync = 1,
                    ),
                    healer,
                ),
            )
            val adapter = LibraryBlobUploadSyncAdapter(context, database.libraryItemSyncDao(), mediaStore, healer)
            val outcome =
                SyncLibraryBlobsToCloudUseCase(adapter, cloudStorage, crypto, userContent, ownerFor("uid-del")) { "uid-del" }("uid-del")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = false), outcome)
            assertTrue(cloudStorage.objects.isEmpty())
        }

    @Test
    fun `clearAllData deletes local library_files and library_previews directories`() =
        runTest {
            val fileDir = File(context.filesDir, LIBRARY_FILES_DIR).apply { mkdirs() }
            val previewDir = File(context.filesDir, LIBRARY_PREVIEWS_DIR).apply { mkdirs() }
            val libraryFile = File(fileDir, "library_synced_doc.pdf").apply { writeBytes(byteArrayOf(1)) }
            val previewFile = File(previewDir, "library_preview_doc.png").apply { writeBytes(byteArrayOf(2)) }

            val cleanup =
                CleanupRepositoryImpl(
                    context = context,
                    database = database,
                    apiKeyManager = testApiKeyManager(context, CoroutineScope(Dispatchers.Unconfined), "lib_cleanup_test"),
                    syncTrigger = RecordingCloudSyncTrigger(),
                    preferencesDataStore = InMemoryPreferencesDataStore(),
                    searchToolSettingsSyncQueue =
                        SearchToolSettingsSyncQueue(InMemoryPreferencesDataStore(), CoroutineScope(Dispatchers.Unconfined)),
                    studioRepository = FakeStudioPort(),
                    embeddingRegenerationCoordinator = testEmbeddingRegenerationCoordinator(),
                    cacCredentialPort = FakeCacCredentialPort(),
                )

            cleanup.clearAllData()

            assertFalse(libraryFile.exists())
            assertFalse(previewFile.exists())
        }

    private suspend fun seedChatAndMessage(db: EnclaveDatabase) {
        db.chatDao().upsert(ChatEntity(id = ChatId("chat-1"), name = "Chat", created = Date(), lastModified = Date(), pinned = false))
        db.messageCommandDao().insertIfAbsent(
            MessageEntity(
                id = MessageId("msg-1"),
                chatId = ChatId("chat-1"),
                content = "doc",
                role = Role.ASSISTANT,
                messageState = MessageState.COMPLETE,
                updatedAt = 1L,
            ),
        )
    }

    private fun snapshotFor(
        collection: String,
        id: String,
        data: Map<String, Any?>,
    ): DocumentSnapshot {
        val collectionRef = mockk<CollectionReference>(relaxed = true)
        every { collectionRef.id } returns collection
        val docRef = mockk<DocumentReference>(relaxed = true)
        every { docRef.parent } returns collectionRef
        return mockk<DocumentSnapshot>(relaxed = true) {
            every { this@mockk.id } returns id
            every { reference } returns docRef
            every { contains(any<String>()) } answers { data.containsKey(firstArg()) }
            every { getString(any()) } answers { data[firstArg<String>()] as? String }
            every { getLong(any()) } answers { data[firstArg<String>()] as? Long }
            every { getBoolean(any()) } answers { data[firstArg<String>()] as? Boolean }
            every { getBlob(any()) } returns null
        }
    }

    private class RealAesGcmCryptoManager : CryptoManagerPort by FakeCryptoManagerPort() {
        private val key = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        private val random = SecureRandom()

        override fun isDeviceKeyAvailable(): Boolean = true

        override fun encryptBytes(
            data: ByteArray,
            aad: ByteArray?,
        ): Result<ByteArray> =
            runCatching {
                val iv = ByteArray(12).also(random::nextBytes)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
                if (aad != null) cipher.updateAAD(aad)
                iv + cipher.doFinal(data)
            }

        override fun decryptBytes(
            ciphertext: ByteArray,
            aad: ByteArray?,
        ): Result<ByteArray> =
            runCatching {
                val iv = ciphertext.copyOfRange(0, 12)
                val payload = ciphertext.copyOfRange(12, ciphertext.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                if (aad != null) cipher.updateAAD(aad)
                cipher.doFinal(payload)
            }
    }
}

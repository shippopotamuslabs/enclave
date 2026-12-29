package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.repository.LibraryPreviewOutcome
import com.browntowndev.enclave.application.port.repository.LibraryPreviewRequest
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.testSensitiveSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File
import java.nio.file.Files

@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@Tag("slow")
class LibraryPreviewAdapterTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var context: Context
    private lateinit var database: EnclaveDatabase
    private lateinit var adapter: LibraryPreviewAdapter
    private lateinit var cloudSyncAdapter: LibraryBlobDownloadSyncAdapter
    private lateinit var tempDir: File

    private val mediaStore = EncryptedMediaFileStore(FakeLocalDataEncryptionServiceCrypto())
    private val healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService(), FakeLoggingPort())

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = currentInMemoryEnclaveDatabase()
        tempDir = Files.createTempDirectory("lib_preview_test").toFile()
        File(File(context.filesDir, LIBRARY_PREVIEWS_DIR), "").deleteOnExit()
        File(context.filesDir, LIBRARY_PREVIEWS_DIR).deleteRecursively()
        cloudSyncAdapter =
            LibraryBlobDownloadSyncAdapter(
                context = context,
                libraryItemDao = database.libraryItemDao(),
                libraryItemSyncDao = database.libraryItemSyncDao(),
                mediaStore = mediaStore,
                healer = healer,
            )
        adapter = adapterWith()
    }

    @Test
    fun `image item stores renderer PNG as encrypted preview asset`() =
        runTest {
            val source = encryptedSourceFile("photo.png", byteArrayOf(9, 9, 9))
            insertRow(item(id = "img-1", mimeType = "image/png", localUri = "file://${source.absolutePath}"))
            var rendererInput: ByteArray? = null
            adapter = adapterWith(imagePreview = { bytes ->
                rendererInput = bytes
                PNG_BYTES
            })

            val outcome = adapter.generatePreview(LibraryPreviewRequest(domainItem(id = "img-1", mimeType = "image/png", localUri = "file://${source.absolutePath}")))

            assertArrayEquals(byteArrayOf(9, 9, 9), rendererInput)
            val asset = outcome as LibraryPreviewOutcome.Asset
            val previewFile = File(asset.previewUri.removePrefix("file://"))
            assertTrue(previewFile.exists())
            assertArrayEquals(PNG_BYTES, mediaStore.readDecryptedOrNull(previewFile))
            assertEquals(asset.previewUri, decryptedRow("img-1").previewUri)
        }

    @Test
    fun `pdf item renders first page through pdf renderer`() =
        runTest {
            val source = encryptedSourceFile("doc.pdf", byteArrayOf(7, 7))
            insertRow(item(id = "pdf-1", mimeType = "application/pdf", localUri = "file://${source.absolutePath}"))
            var rendererInput: ByteArray? = null
            adapter = adapterWith(pdfPage = { bytes ->
                rendererInput = bytes
                PNG_BYTES
            })

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(domainItem(id = "pdf-1", mimeType = "application/pdf", localUri = "file://${source.absolutePath}")),
                )

            assertArrayEquals(byteArrayOf(7, 7), rendererInput)
            assertTrue(outcome is LibraryPreviewOutcome.Asset)
        }

    @Test
    fun `html item snapshots decrypted html text`() =
        runTest {
            val html = "<html><body><h1>Hi</h1></body></html>"
            val source = encryptedSourceFile("page.html", html.toByteArray())
            insertRow(item(id = "html-1", mimeType = "text/html", localUri = "file://${source.absolutePath}"))
            var rendererInput: String? = null
            adapter = adapterWith(htmlSnapshot = { text ->
                rendererInput = text
                PNG_BYTES
            })

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(domainItem(id = "html-1", mimeType = "text/html", localUri = "file://${source.absolutePath}")),
                )

            assertEquals(html, rendererInput)
            assertTrue(outcome is LibraryPreviewOutcome.Asset)
        }

    @Test
    fun `docx with sidecar renders sidecar bytes not primary bytes`() =
        runTest {
            val docxMime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            val primary = encryptedSourceFile("report.docx", byteArrayOf(1, 1))
            insertRow(item(id = "docx-1", mimeType = docxMime, localUri = "file://${primary.absolutePath}"))
            val sidecar = byteArrayOf(5, 5, 5, 5)
            var rendererInput: ByteArray? = null
            adapter = adapterWith(pdfPage = { bytes ->
                rendererInput = bytes
                PNG_BYTES
            })

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        item = domainItem(id = "docx-1", mimeType = docxMime, localUri = "file://${primary.absolutePath}"),
                        sidecarPreviewBytes = sidecar,
                    ),
                )

            assertArrayEquals(sidecar, rendererInput)
            assertTrue(outcome is LibraryPreviewOutcome.Asset)
        }

    @Test
    fun `docx without sidecar degrades to type tile`() =
        runTest {
            val docxMime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            val primary = encryptedSourceFile("report.docx", byteArrayOf(1, 1))
            insertRow(item(id = "docx-2", mimeType = docxMime, localUri = "file://${primary.absolutePath}"))

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(domainItem(id = "docx-2", mimeType = docxMime, localUri = "file://${primary.absolutePath}")),
                )

            assertEquals(LibraryPreviewOutcome.TypeTile, outcome)
            assertNull(decryptedRow("docx-2").previewUri)
        }

    @Test
    fun `markdown item stores excerpt and marks row pending sync`() =
        runTest {
            val markdown = "# Quarterly Plan\n\nSee [the budget](https://example.com) for details."
            val source = encryptedSourceFile("notes.md", markdown.toByteArray())
            insertRow(item(id = "md-1", mimeType = "text/markdown", localUri = "file://${source.absolutePath}"))

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(domainItem(id = "md-1", mimeType = "text/markdown", localUri = "file://${source.absolutePath}")),
                )

            assertEquals(LibraryPreviewOutcome.TextExcerpt("# Quarterly Plan\n\nSee the budget for details."), outcome)
            val row = decryptedRow("md-1")
            assertEquals("# Quarterly Plan\n\nSee the budget for details.", row.extractedText)
            assertEquals(1, row.pendingSync)
        }

    @Test
    fun `docgen json item renders preview from document json`() =
        runTest {
            insertRow(item(id = "docgen-1", mimeType = "application/pdf", localUri = ""))
            var rendererInput: String? = null
            adapter = adapterWith(documentJson = { json ->
                rendererInput = json
                PNG_BYTES
            })

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        domainItem(id = "docgen-1", mimeType = "application/pdf", localUri = "", documentJson = "{\"title\":\"Plan\"}"),
                    ),
                )

            assertEquals("{\"title\":\"Plan\"}", rendererInput)
            assertTrue(outcome is LibraryPreviewOutcome.Asset)
        }

    @Test
    fun `docgen office item renders preview from pdf twin`() =
        runTest {
            insertRow(item(id = "docx-1", mimeType = DOCX_MIME, localUri = "file:///ignored.docx"))
            var rendererInput: String? = null
            var pdfPageCalled = false
            adapter = adapterWith(
                pdfPage = { pdfPageCalled = true; PNG_BYTES },
                documentJson = { json ->
                    rendererInput = json
                    PNG_BYTES
                },
            )

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        domainItem(
                            id = "docx-1",
                            mimeType = DOCX_MIME,
                            localUri = "file:///ignored.docx",
                            documentJson = "{\"title\":\"Contract\"}",
                            sourceKind = LibrarySourceKind.DOCGEN,
                        ),
                    ),
                )

            assertEquals("{\"title\":\"Contract\"}", rendererInput)
            assertTrue(!pdfPageCalled)
            val asset = outcome as LibraryPreviewOutcome.Asset
            assertEquals(asset.previewUri, decryptedRow("docx-1").previewUri)
        }

    @Test
    fun `docgen xlsx and pptx items render preview from pdf twin`() =
        runTest {
            val inputs = mutableListOf<String>()
            adapter = adapterWith(documentJson = { json ->
                inputs += json
                PNG_BYTES
            })
            val xlsxOutcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        domainItem(
                            id = "xlsx-1",
                            mimeType = XLSX_MIME,
                            localUri = "file:///sheet.xlsx",
                            documentJson = "{\"title\":\"Forecast\"}",
                            sourceKind = LibrarySourceKind.DOCGEN,
                        ),
                    ),
                )
            val pptxOutcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        domainItem(
                            id = "pptx-1",
                            mimeType = PPTX_MIME,
                            localUri = "file:///deck.pptx",
                            documentJson = "{\"title\":\"Deck\"}",
                            sourceKind = LibrarySourceKind.DOCGEN,
                        ),
                    ),
                )

            assertEquals(listOf("{\"title\":\"Forecast\"}", "{\"title\":\"Deck\"}"), inputs)
            assertTrue(xlsxOutcome is LibraryPreviewOutcome.Asset)
            assertTrue(pptxOutcome is LibraryPreviewOutcome.Asset)
        }

    @Test
    fun `docgen office twin null or throw degrades to type tile without touching pdf renderer`() =
        runTest {
            var pdfPageCalled = false
            adapter = adapterWith(
                pdfPage = { pdfPageCalled = true; PNG_BYTES },
                documentJson = { null },
            )
            val nullOutcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        domainItem(
                            id = "docx-null",
                            mimeType = DOCX_MIME,
                            localUri = "file:///a.docx",
                            documentJson = "{}",
                            sourceKind = LibrarySourceKind.DOCGEN,
                        ),
                    ),
                )

            adapter = adapterWith(
                pdfPage = { pdfPageCalled = true; PNG_BYTES },
                documentJson = { throw IllegalStateException("native rendition failed") },
            )
            val throwOutcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        domainItem(
                            id = "docx-throw",
                            mimeType = DOCX_MIME,
                            localUri = "file:///b.docx",
                            documentJson = "{}",
                            sourceKind = LibrarySourceKind.DOCGEN,
                        ),
                    ),
                )

            assertEquals(LibraryPreviewOutcome.TypeTile, nullOutcome)
            assertEquals(LibraryPreviewOutcome.TypeTile, throwOutcome)
            assertTrue(!pdfPageCalled)
        }

    @Test
    fun `sidecar beats docgen twin and pdf items keep stored bytes path`() =
        runTest {
            var documentJsonCalled = false
            var pdfPageInput: ByteArray? = null
            adapter = adapterWith(
                pdfPage = { bytes ->
                    pdfPageInput = bytes
                    PNG_BYTES
                },
                documentJson = {
                    documentJsonCalled = true
                    PNG_BYTES
                },
            )

            val sidecarOutcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        item =
                            domainItem(
                                id = "docx-sidecar",
                                mimeType = DOCX_MIME,
                                localUri = "file:///a.docx",
                                documentJson = "{}",
                                sourceKind = LibrarySourceKind.DOCGEN,
                            ),
                        sidecarPreviewBytes = byteArrayOf(5, 5),
                    ),
                )
            assertTrue(sidecarOutcome is LibraryPreviewOutcome.Asset)
            assertArrayEquals(byteArrayOf(5, 5), pdfPageInput)
            assertTrue(!documentJsonCalled)

            val pdfSource = encryptedSourceFile("twin.pdf", byteArrayOf(7, 7))
            val pdfOutcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        domainItem(
                            id = "pdf-1",
                            mimeType = "application/pdf",
                            localUri = "file://${pdfSource.absolutePath}",
                            documentJson = "{}",
                            sourceKind = LibrarySourceKind.DOCGEN,
                        ),
                    ),
                )
            assertTrue(pdfOutcome is LibraryPreviewOutcome.Asset)
            assertArrayEquals(byteArrayOf(7, 7), pdfPageInput)
            assertTrue(!documentJsonCalled)
        }

    @Test
    fun `cac office item with document json keeps type tile`() =
        runTest {
            var documentJsonCalled = false
            adapter = adapterWith(documentJson = { documentJsonCalled = true; PNG_BYTES })

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        domainItem(
                            id = "docx-cac",
                            mimeType = DOCX_MIME,
                            localUri = "file:///cac.docx",
                            documentJson = "{}",
                            sourceKind = LibrarySourceKind.CAC,
                        ),
                    ),
                )

            assertEquals(LibraryPreviewOutcome.TypeTile, outcome)
            assertTrue(!documentJsonCalled)
        }

    @Test
    fun `missing local file degrades to type tile`() =
        runTest {
            insertRow(item(id = "gone-1", mimeType = "application/pdf", localUri = "file://${tempDir.absolutePath}/missing.pdf"))

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(
                        domainItem(id = "gone-1", mimeType = "application/pdf", localUri = "file://${tempDir.absolutePath}/missing.pdf"),
                    ),
                )

            assertEquals(LibraryPreviewOutcome.TypeTile, outcome)
        }

    @Test
    fun `renderer failure degrades to type tile without throwing`() =
        runTest {
            val source = encryptedSourceFile("broken.png", byteArrayOf(3))
            insertRow(item(id = "img-bad", mimeType = "image/png", localUri = "file://${source.absolutePath}"))
            adapter = adapterWith(imagePreview = { null })

            val outcome =
                adapter.generatePreview(
                    LibraryPreviewRequest(domainItem(id = "img-bad", mimeType = "image/png", localUri = "file://${source.absolutePath}")),
                )

            assertEquals(LibraryPreviewOutcome.TypeTile, outcome)
            assertNull(decryptedRow("img-bad").previewUri)
        }


    private fun adapterWith(
        imagePreview: (ByteArray) -> ByteArray? = { PNG_BYTES },
        videoFrame: (ByteArray) -> ByteArray? = { PNG_BYTES },
        pdfPage: (ByteArray) -> ByteArray? = { PNG_BYTES },
        htmlSnapshot: suspend (String) -> ByteArray? = { PNG_BYTES },
        documentJson: suspend (String) -> ByteArray? = { PNG_BYTES },
    ): LibraryPreviewAdapter =
        LibraryPreviewAdapter(
            context = context,
            mediaStore = mediaStore,
            cloudSyncPort = cloudSyncAdapter,
            libraryItemSyncDao = database.libraryItemSyncDao(),
            healer = healer,
            loggingPort = FakeLoggingPort(),
            renderers =
                LibraryPreviewRenderers(
                    imagePreview = imagePreview,
                    videoFrame = videoFrame,
                    pdfPage = pdfPage,
                    htmlSnapshot = htmlSnapshot,
                    documentJson = documentJson,
                ),
        )

    private fun encryptedSourceFile(
        name: String,
        plaintext: ByteArray,
    ): File {
        val file = File(tempDir, name)
        mediaStore.writeEncryptedOrThrow(file, plaintext)
        return file
    }

    private suspend fun insertRow(entity: LibraryItemEntity) {
        database.libraryItemDao().insertItem(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
    }

    private suspend fun decryptedRow(id: String): LibraryItemEntity =
        SensitiveEntityFieldEncryptors.decrypt(
            requireNotNull(database.libraryItemDao().getItemById(id)),
            healer,
            null,
        )

    private fun domainItem(
        id: String,
        mimeType: String,
        localUri: String = "",
        documentJson: String? = null,
        sourceKind: LibrarySourceKind = LibrarySourceKind.CAC,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = "Title $id",
            mimeType = mimeType,
            segment = LibrarySegment.DOCUMENTS,
            createdAt = 1_000L,
            modifiedAt = 1_000L,
            provenance = LibraryProvenance(sourceKind = sourceKind),
            localUri = localUri,
            documentJson = documentJson,
        )

    private fun item(
        id: String,
        mimeType: String,
        localUri: String,
    ): LibraryItemEntity =
        LibraryItemEntity(
            id = id,
            title = "Title $id",
            mimeType = mimeType,
            segment = "DOCUMENTS",
            sourceKind = "CAC",
            syncStatus = "PENDING_UPLOAD",
            localUri = localUri,
            pendingSync = 1,
            updatedAt = 100L,
        )

    private companion object {
        val PNG_BYTES: ByteArray = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        const val DOCX_MIME: String = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val XLSX_MIME: String = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val PPTX_MIME: String = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    }
}

private class FakeLocalDataEncryptionServiceCrypto : com.browntowndev.enclave.application.port.security.CryptoManagerPort by
    com.browntowndev.enclave.core.testing.FakeCryptoManagerPort() {
    private val key = javax.crypto.spec.SecretKeySpec(ByteArray(32) { (it + 7).toByte() }, "AES")
    private val random = java.security.SecureRandom()

    override fun hasCachedKey(): Boolean = true

    override fun encryptBytes(
        data: ByteArray,
        aad: ByteArray?,
    ): Result<ByteArray> =
        runCatching {
            val iv = ByteArray(12).also(random::nextBytes)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, iv))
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
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, iv))
            if (aad != null) cipher.updateAAD(aad)
            cipher.doFinal(payload)
        }
}

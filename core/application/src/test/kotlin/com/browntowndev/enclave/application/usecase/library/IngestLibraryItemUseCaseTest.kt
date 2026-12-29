package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.library.LibrarySyncState
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class IngestLibraryItemUseCaseTest {
    private val fakePort = FakeLibraryItemPort()
    private val clock =
        object : Clock {
            override fun currentTimeMillis(): Long = NOW
        }
    private lateinit var useCase: IngestLibraryItemUseCase

    @BeforeEach
    fun setUp() {
        useCase = IngestLibraryItemUseCase(fakePort, clock)
    }

    @Test
    fun invoke_studioMediaCreatesPendingUploadItem() =
        runTest {
            val item =
                useCase(
                    LibraryIngestRequest(
                        title = "cat prompt",
                        mimeType = "image/png",
                        segment = LibrarySegment.MEDIA,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.STUDIO_MEDIA),
                        localUri = "file:///files/studio_1.png",
                        prompt = "cat prompt",
                        mediaType = "IMAGE",
                    ),
                )

            assertNotNull(item)
            assertEquals(LibrarySyncState.PENDING_UPLOAD, item?.syncState)
            assertEquals("file:///files/studio_1.png", item?.localUri)
            assertEquals(NOW, item?.createdAt)
            assertEquals(1, fakePort.allItems().size)
        }

    @Test
    fun invoke_docgenCreatesLocalOnlyItemWithMessageProvenance() =
        runTest {
            val item =
                useCase(
                    LibraryIngestRequest(
                        id = "artifact-1",
                        title = "Quarterly Plan",
                        mimeType = "application/pdf",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance =
                            LibraryProvenance(
                                sourceKind = LibrarySourceKind.DOCGEN,
                            ),
                        documentJson = "{\"title\":\"Quarterly Plan\"}",
                    ),
                )

            assertEquals("artifact-1", item?.id)
            assertEquals(LibrarySyncState.LOCAL_ONLY, item?.syncState)
            assertEquals("{\"title\":\"Quarterly Plan\"}", item?.documentJson)
        }

    @Test
    fun invoke_blankDocgenReturnsExistingWithoutWrite() =
        runTest {
            val created =
                useCase(
                    LibraryIngestRequest(
                        id = "artifact-2",
                        title = "Kept",
                        mimeType = "application/pdf",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN),
                        documentJson = "{\"title\":\"Kept\"}",
                    ),
                )
            val afterBlank =
                useCase(
                    LibraryIngestRequest(
                        id = "artifact-2",
                        title = "Kept",
                        mimeType = "application/pdf",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN),
                        documentJson = "",
                    ),
                )

            assertEquals(created, afterBlank)
            assertEquals(1, fakePort.allItems().size)
        }

    @Test
    fun invoke_blankDocgenWithoutExistingReturnsNull() =
        runTest {
            val item =
                useCase(
                    LibraryIngestRequest(
                        id = "artifact-3",
                        title = "Nothing",
                        mimeType = "application/pdf",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN),
                        documentJson = "  ",
                    ),
                )

            assertNull(item)
            assertEquals(0, fakePort.allItems().size)
        }

    @Test
    fun invoke_reingestPreservesPreviewPinsAndSchemaLinkage() =
        runTest {
            fakePort.upsertItem(
                storedItem(id = "item-1").copy(
                    previewUri = "file:///previews/library_preview_v2_item-1.png",
                    extractedText = "stored excerpt",
                    pinnedInLibrary = true,
                    remoteUrl = "https://example.invalid/item-1",
                    schemaVersion = 3,
                    schemaHash = "abc",
                ),
            )

            val item =
                useCase(
                    LibraryIngestRequest(
                        id = "item-1",
                        title = "Renamed",
                        mimeType = "text/html",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "s-1"),
                        documentJson = "<html>v2</html>",
                    ),
                )

            assertEquals("Renamed", item?.title)
            assertEquals("file:///previews/library_preview_v2_item-1.png", item?.previewUri)
            assertEquals("stored excerpt", item?.extractedText)
            assertTrue(item?.pinnedInLibrary == true)
            assertEquals("https://example.invalid/item-1", item?.remoteUrl)
            assertEquals(3, item?.schemaVersion)
            assertEquals("abc", item?.schemaHash)
        }

    @Test
    fun invoke_sessionAndContentHashDedupesCacIngest() =
        runTest {
            fakePort.upsertItem(
                storedItem(id = "cac-1").copy(
                    provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "s-9"),
                    contentHash = "hash-9",
                ),
            )

            val item =
                useCase(
                    LibraryIngestRequest(
                        title = "Report.pdf",
                        mimeType = "application/pdf",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "s-9"),
                        contentHash = "hash-9",
                        localUri = "file:///files/report.pdf",
                    ),
                )

            assertEquals("cac-1", item?.id)
            assertEquals(1, fakePort.allItems().size)
        }

    @Test
    fun invoke_preserveSyncStateKeepsUploadedOnMetadataEdit() =
        runTest {
            fakePort.upsertItem(storedItem(id = "item-2").copy(syncState = LibrarySyncState.UPLOADED))

            val item =
                useCase(
                    LibraryIngestRequest(
                        id = "item-2",
                        title = "New prompt",
                        mimeType = "image/png",
                        segment = LibrarySegment.MEDIA,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.STUDIO_MEDIA),
                        preserveExistingSyncState = true,
                    ),
                )

            assertEquals(LibrarySyncState.UPLOADED, item?.syncState)
        }

    @Test
    fun invoke_sessionDedupeKeepsExistingIdWhenRequestCarriesFreshId() =
        runTest {
            fakePort.upsertItem(
                storedItem(id = "cac-kept").copy(
                    provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "s-7"),
                    contentHash = "hash-7",
                ),
            )

            val item =
                useCase(
                    LibraryIngestRequest(
                        id = "fresh-id",
                        title = "Report.pdf",
                        mimeType = "application/pdf",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "s-7"),
                        contentHash = "hash-7",
                    ),
                )

            assertEquals("cac-kept", item?.id)
            assertEquals(1, fakePort.allItems().size)
        }

    @Test
    fun invoke_clearFolderClearsStoredFolderOnMetadataEdit() =
        runTest {
            fakePort.upsertItem(storedItem(id = "item-3").copy(folderId = "album-1"))

            val cleared =
                useCase(
                    LibraryIngestRequest(
                        id = "item-3",
                        title = "Moved out",
                        mimeType = "image/png",
                        segment = LibrarySegment.MEDIA,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.STUDIO_MEDIA),
                        clearFolder = true,
                    ),
                )
            val kept =
                useCase(
                    LibraryIngestRequest(
                        id = "item-3",
                        title = "No flag",
                        mimeType = "image/png",
                        segment = LibrarySegment.MEDIA,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.STUDIO_MEDIA),
                    ),
                )

            assertNull(cleared?.folderId)
            assertNull(kept?.folderId)
        }

    @Test
    fun invoke_replacesItemIdKeepsExistingIdentityOverFreshArtifactId() =
        runTest {
            fakePort.upsertItem(
                storedItem(id = "kept-doc").copy(
                    folderId = "folder-9",
                    pinnedInLibrary = true,
                    pinnedToHistory = true,
                ),
            )

            val item =
                useCase(
                    LibraryIngestRequest(
                        id = "fresh-artifact-id",
                        replacesItemId = "kept-doc",
                        title = "Budget v2",
                        mimeType = "text/html",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "s-2"),
                        documentJson = "<html>v2</html>",
                    ),
                )

            assertEquals("kept-doc", item?.id)
            assertEquals("Budget v2", item?.title)
            assertEquals("folder-9", item?.folderId)
            assertTrue(item?.pinnedInLibrary == true)
            assertTrue(item?.pinnedToHistory == true)
            assertEquals(1, fakePort.allItems().size)
        }

    private fun storedItem(id: String): LibraryItem =
        LibraryItem(
            id = id,
            title = "Stored",
            mimeType = "application/pdf",
            segment = LibrarySegment.DOCUMENTS,
            createdAt = 10L,
            modifiedAt = 20L,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN),
        )

    private companion object {
        const val NOW: Long = 1_700_000_000_000L
    }
}

private suspend fun FakeLibraryItemPort.allItems(): List<LibraryItem> = observeAllItems().first()

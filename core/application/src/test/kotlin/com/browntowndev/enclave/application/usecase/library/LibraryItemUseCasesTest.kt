package com.browntowndev.enclave.application.usecase.library

import app.cash.turbine.test
import com.browntowndev.enclave.core.testing.FakeLibraryFolderPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.core.testing.snapshot
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class LibraryItemUseCasesTest {
    private val itemPort = FakeLibraryItemPort()
    private val folderPort = FakeLibraryFolderPort()
    private var currentTime = 10_000L
    private val clock =
        object : Clock {
            override fun currentTimeMillis(): Long = currentTime
        }

    private val observeItems = ObserveLibraryItemsUseCase(itemPort)
    private val observeItemsInFolder = ObserveLibraryItemsInFolderUseCase(itemPort)
    private val getItemById = GetLibraryItemByIdUseCase(itemPort)
    private val moveItems = MoveLibraryItemsToFolderUseCase(itemPort, folderPort)
    private val setPinnedInLibrary = SetLibraryItemPinnedUseCase(itemPort)
    private val setPinnedToHistory = SetLibraryItemPinnedToHistoryUseCase(itemPort)
    private val recordOpened = RecordLibraryItemOpenedUseCase(itemPort, clock)
    private val deleteItems = DeleteLibraryItemsUseCase(itemPort)

    @Test
    fun observeItems_filtersBySegment() =
        runTest {
            val media = item("m1", LibrarySegment.MEDIA, LibrarySourceKind.STUDIO_MEDIA)
            val doc = item("d1", LibrarySegment.DOCUMENTS, LibrarySourceKind.DOCGEN)
            itemPort.seed(media, doc)

            observeItems(LibrarySegment.MEDIA).test {
                assertEquals(listOf(media), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            observeItems(LibrarySegment.DOCUMENTS).test {
                assertEquals(listOf(doc), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun observeItemsInFolder_normalizesDefaultMediaFolderToNull() =
        runTest {
            val defaultMedia = item("m1", LibrarySegment.MEDIA, LibrarySourceKind.STUDIO_MEDIA, folderId = null)
            itemPort.seed(defaultMedia)

            observeItemsInFolder(LibrarySegment.MEDIA, LibraryFolder.DEFAULT_MEDIA_FOLDER_ID).test {
                assertEquals(listOf(defaultMedia), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun moveItemsToFolder_movesWithinSegmentAndNormalizesDefaultMediaFolder() =
        runTest {
            val mediaFolder = folderPort.createFolder("Shots", LibrarySegment.MEDIA)
            val media = item("m1", LibrarySegment.MEDIA, LibrarySourceKind.STUDIO_MEDIA)
            itemPort.seed(media)

            moveItems(listOf("m1"), LibrarySegment.MEDIA, mediaFolder.id)
            assertEquals(mediaFolder.id, getItemById("m1")?.folderId)

            moveItems(listOf("m1"), LibrarySegment.MEDIA, LibraryFolder.DEFAULT_MEDIA_FOLDER_ID)
            assertNull(getItemById("m1")?.folderId)
        }

    @Test
    fun moveItemsToFolder_rejectsCrossSegmentAndMissingFolder() =
        runTest {
            val docFolder = folderPort.createFolder("Guides", LibrarySegment.DOCUMENTS)
            val media = item("m1", LibrarySegment.MEDIA, LibrarySourceKind.STUDIO_MEDIA)
            itemPort.seed(media)

            assertFailsWith<IllegalArgumentException> {
                moveItems(listOf("m1"), LibrarySegment.MEDIA, docFolder.id)
            }
            assertFailsWith<IllegalArgumentException> {
                moveItems(listOf("m1"), LibrarySegment.MEDIA, "missing-folder")
            }
            assertNull(getItemById("m1")?.folderId)
        }

    @Test
    fun pinFlags_areIndependent() =
        runTest {
            itemPort.seed(item("d1", LibrarySegment.DOCUMENTS, LibrarySourceKind.CAC))

            setPinnedInLibrary("d1", true)
            val afterLibraryPin = getItemById("d1")
            assertTrue(afterLibraryPin?.pinnedInLibrary == true)
            assertFalse(afterLibraryPin?.pinnedToHistory == true)

            setPinnedToHistory("d1", true)
            setPinnedInLibrary("d1", false)
            val afterHistoryPin = getItemById("d1")
            assertFalse(afterHistoryPin?.pinnedInLibrary == true)
            assertTrue(afterHistoryPin?.pinnedToHistory == true)
        }

    @Test
    fun recordOpened_usesInjectedClock() =
        runTest {
            itemPort.seed(item("d1", LibrarySegment.DOCUMENTS, LibrarySourceKind.DOCGEN))
            currentTime = 42_000L

            recordOpened("d1")
            assertEquals(42_000L, getItemById("d1")?.lastOpenedAt)
        }

    @Test
    fun deleteItems_removesSpecifiedItems() =
        runTest {
            itemPort.seed(
                item("d1", LibrarySegment.DOCUMENTS, LibrarySourceKind.DOCGEN),
                item("d2", LibrarySegment.DOCUMENTS, LibrarySourceKind.CAC),
            )

            deleteItems(emptyList())
            assertEquals(2, itemPort.snapshot().size)

            deleteItems(listOf("d1"))
            assertEquals(listOf("d2"), itemPort.snapshot().map { it.id })
        }

    private fun item(
        id: String,
        segment: LibrarySegment,
        sourceKind: LibrarySourceKind,
        folderId: String? = null,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = "Item $id",
            mimeType = if (segment == LibrarySegment.MEDIA) "image/png" else "application/pdf",
            segment = segment,
            folderId = folderId,
            createdAt = 1_000L,
            modifiedAt = 1_000L,
            provenance = LibraryProvenance(sourceKind = sourceKind),
        )
}

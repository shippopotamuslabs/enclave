package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.library.CreateLibraryFolderUseCase
import com.browntowndev.enclave.application.usecase.library.DeleteLibraryFolderUseCase
import com.browntowndev.enclave.application.usecase.library.DeleteLibraryItemsUseCase
import com.browntowndev.enclave.application.usecase.library.MoveLibraryItemsToFolderUseCase
import com.browntowndev.enclave.application.usecase.library.ObserveLibraryFoldersUseCase
import com.browntowndev.enclave.application.usecase.library.ObserveLibraryItemsUseCase
import com.browntowndev.enclave.application.usecase.library.ReadLibraryItemBytesUseCase
import com.browntowndev.enclave.application.usecase.library.ShareLibraryDocumentsUseCase
import com.browntowndev.enclave.application.usecase.library.RecordLibraryItemOpenedUseCase
import com.browntowndev.enclave.application.usecase.library.RenameLibraryFolderUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedUseCase
import com.browntowndev.enclave.core.testing.FakeLibraryBlobUploadSyncPort
import com.browntowndev.enclave.core.testing.FakeLibraryFolderPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.core.testing.snapshot
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Documents segment controller behavior (ENC-1086). */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryDocumentsControllerTest {
    private val fixedClock =
        object : Clock {
            override fun currentTimeMillis(): Long = NOW
        }

    private fun folder(
        id: String,
        name: String,
    ): LibraryFolder =
        LibraryFolder(
            id = id,
            name = name,
            segment = LibrarySegment.DOCUMENTS,
            createdAt = 1L,
            updatedAt = 1L,
        )

    private fun document(
        id: String,
        title: String = id,
        pinned: Boolean = false,
        folderId: String? = null,
        createdAt: Long = 0L,
        modifiedAt: Long = 0L,
        lastOpenedAt: Long? = null,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = title,
            mimeType = "application/pdf",
            segment = LibrarySegment.DOCUMENTS,
            folderId = folderId,
            pinnedInLibrary = pinned,
            createdAt = createdAt,
            modifiedAt = modifiedAt,
            lastOpenedAt = lastOpenedAt,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN),
            localUri = "file:///$id.pdf",
        )

    private fun controller(
        scope: kotlinx.coroutines.CoroutineScope,
        itemPort: FakeLibraryItemPort,
        folderPort: FakeLibraryFolderPort,
        sharePort: FakeShareMediaPort = FakeShareMediaPort(),
    ): LibraryDocumentsController =
        LibraryDocumentsController(
            scope = scope,
            deps =
                LibraryDocumentDeps(
                    observeLibraryItems = ObserveLibraryItemsUseCase(itemPort),
                    observeLibraryFolders = ObserveLibraryFoldersUseCase(folderPort),
                    createLibraryFolder = CreateLibraryFolderUseCase(folderPort),
                    renameLibraryFolder = RenameLibraryFolderUseCase(folderPort),
                    deleteLibraryFolder = DeleteLibraryFolderUseCase(folderPort),
                    moveLibraryItemsToFolder = MoveLibraryItemsToFolderUseCase(itemPort, folderPort),
                ),
            actionDeps =
                LibraryDocumentActionDeps(
                    setLibraryItemPinned = SetLibraryItemPinnedUseCase(itemPort),
                    deleteLibraryItems = DeleteLibraryItemsUseCase(itemPort),
                    recordLibraryItemOpened = RecordLibraryItemOpenedUseCase(itemPort, fixedClock),
                    shareLibraryDocuments =
                        ShareLibraryDocumentsUseCase(
                            ReadLibraryItemBytesUseCase(itemPort, FakeLibraryBlobUploadSyncPort()),
                            sharePort,
                        ),
                    clock = fixedClock,
                ),
            errorHandler = FakeViewModelErrorHandler(),
        )

    @Test
    fun `root state splits pinned and unpinned and sorts by last opened`() =
        runTest(UnconfinedTestDispatcher()) {
            val itemPort = FakeLibraryItemPort()
            val folderPort = FakeLibraryFolderPort()
            itemPort.seed(
                document("a", lastOpenedAt = 100L, modifiedAt = 300L),
                document("b", pinned = true, lastOpenedAt = 50L),
                document("c", lastOpenedAt = 200L, modifiedAt = 100L),
                document("d", title = "Alpha", lastOpenedAt = null, modifiedAt = 400L),
            )
            val controller = controller(backgroundScope, itemPort, folderPort)

            val state = controller.state.first { !it.isLoading }

            assertEquals(listOf("b"), state.pinnedItems.map { it.id })
            assertEquals(listOf("c", "a", "d"), state.items.map { it.id })

            controller.onSortSelected(LibraryDocumentSort.TITLE)
            val byTitle = controller.state.first { it.sort == LibraryDocumentSort.TITLE }
            assertEquals(listOf("a", "d", "c"), byTitle.items.map { it.id })

            controller.onSortSelected(LibraryDocumentSort.LAST_MODIFIED)
            val byModified = controller.state.first { it.sort == LibraryDocumentSort.LAST_MODIFIED }
            assertEquals(listOf("d", "a", "c"), byModified.items.map { it.id })
        }

    @Test
    fun `folder selection filters items and folder counts follow membership`() =
        runTest(UnconfinedTestDispatcher()) {
            val itemPort = FakeLibraryItemPort()
            val folderPort = FakeLibraryFolderPort()
            folderPort.seed(
                folder("f1", "Work"),
                folder("f2", "Home"),
            )
            itemPort.seed(
                document("a", folderId = "f1"),
                document("b", folderId = "f1", pinned = true),
                document("c"),
            )
            val controller = controller(backgroundScope, itemPort, folderPort)

            val root = controller.state.first { !it.isLoading }
            assertEquals(listOf("Home", "Work"), root.folders.map { it.name })
            assertEquals(2, root.folders.first { it.id == "f1" }.itemCount)
            assertEquals(listOf("c"), root.items.map { it.id })

            controller.onFolderSelected("f1")
            val folder = controller.state.first { it.selectedFolderId == "f1" }
            assertEquals("Work", folder.selectedFolderName)
            assertTrue(folder.items.map { it.id }.toSet() == setOf("a", "b"))
        }

    @Test
    fun `selection move lands items in the target folder and clears selection`() =
        runTest(UnconfinedTestDispatcher()) {
            val itemPort = FakeLibraryItemPort()
            val folderPort = FakeLibraryFolderPort()
            folderPort.seed(folder("f1", "Work"))
            itemPort.seed(document("a"), document("b"))
            val controller = controller(backgroundScope, itemPort, folderPort)
            controller.state.first { !it.isLoading }

            controller.toggleSelected("a")
            controller.toggleSelected("b")
            controller.mutations.moveSelected("f1")
            testScheduler.advanceUntilIdle()

            val state = controller.state.first { !it.isSelectionMode }
            assertTrue(state.selectedIds.isEmpty())
            assertEquals(setOf("f1"), itemPort.snapshot().filter { it.id == "a" || it.id == "b" }.map { it.folderId }.toSet())
        }

    @Test
    fun `pin toggle and folder create rename delete round trip through fakes`() =
        runTest(UnconfinedTestDispatcher()) {
            val itemPort = FakeLibraryItemPort()
            val folderPort = FakeLibraryFolderPort()
            itemPort.seed(document("a"))
            val controller = controller(backgroundScope, itemPort, folderPort)
            controller.state.first { !it.isLoading }

            controller.mutations.togglePinned("a", pinned = true)
            testScheduler.advanceUntilIdle()
            assertTrue(requireNotNull(itemPort.getItemById("a")).pinnedInLibrary)

            controller.mutations.createFolder("Trips")
            testScheduler.advanceUntilIdle()
            val created = folderPort.snapshot().single { it.name == "Trips" }
            controller.mutations.renameFolder(created.id, "Travel")
            testScheduler.advanceUntilIdle()
            assertEquals("Travel", folderPort.snapshot().single { it.id == created.id }.name)

            controller.mutations.deleteFolder(created.id)
            testScheduler.advanceUntilIdle()
            assertTrue(folderPort.snapshot().none { it.id == created.id })
        }

    @Test
    fun `layout toggle flips grid and list`() =
        runTest(UnconfinedTestDispatcher()) {
            val controller = controller(backgroundScope, FakeLibraryItemPort(), FakeLibraryFolderPort())
            controller.state.first { !it.isLoading }

            controller.onLayoutToggled()

            assertEquals(LibraryDocumentLayout.LIST, controller.state.first { it.layout == LibraryDocumentLayout.LIST }.layout)
        }

    private companion object {
        const val NOW: Long = 1_700_000_000_000L
    }
}

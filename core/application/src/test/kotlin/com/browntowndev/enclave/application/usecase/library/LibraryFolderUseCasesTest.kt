package com.browntowndev.enclave.application.usecase.library

import app.cash.turbine.test
import com.browntowndev.enclave.core.testing.FakeLibraryFolderPort
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class LibraryFolderUseCasesTest {
    private val folderPort = FakeLibraryFolderPort(nowMillis = { 5_000L })
    private val observeFolders = ObserveLibraryFoldersUseCase(folderPort)
    private val createFolder = CreateLibraryFolderUseCase(folderPort)
    private val renameFolder = RenameLibraryFolderUseCase(folderPort)
    private val deleteFolder = DeleteLibraryFolderUseCase(folderPort)

    @Test
    fun createFolder_trimsNameAndIsolatesBySegment() =
        runTest {
            val mediaFolder = createFolder("  Favorites  ", LibrarySegment.MEDIA)
            val docFolder = createFolder("  Guides  ", LibrarySegment.DOCUMENTS)

            assertEquals("Favorites", mediaFolder.name)
            assertEquals(LibrarySegment.MEDIA, mediaFolder.segment)
            assertEquals("Guides", docFolder.name)
            assertEquals(LibrarySegment.DOCUMENTS, docFolder.segment)

            observeFolders(LibrarySegment.MEDIA).test {
                assertEquals(listOf(mediaFolder), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            observeFolders(LibrarySegment.DOCUMENTS).test {
                assertEquals(listOf(docFolder), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun createFolder_rejectsBlankName() =
        runTest {
            assertFailsWith<IllegalArgumentException> {
                createFolder("   ", LibrarySegment.DOCUMENTS)
            }
            assertTrue(folderPort.snapshot().isEmpty())
        }

    @Test
    fun renameFolder_trimsAndRejectsBlankOrDefaultFolder() =
        runTest {
            val created = createFolder("Drafts", LibrarySegment.DOCUMENTS)
            renameFolder(created.id, "  Published  ")
            assertEquals("Published", folderPort.snapshot().single().name)

            assertFailsWith<IllegalArgumentException> {
                renameFolder(LibraryFolder.DEFAULT_MEDIA_FOLDER_ID, "Renamed")
            }
            assertFailsWith<IllegalArgumentException> {
                renameFolder(created.id, "  ")
            }
        }

    @Test
    fun deleteFolder_deletesCustomFolderAndRejectsDefault() =
        runTest {
            val created = createFolder("Archive", LibrarySegment.MEDIA)
            deleteFolder(created.id)
            assertTrue(folderPort.snapshot().isEmpty())

            assertFailsWith<IllegalArgumentException> {
                deleteFolder(LibraryFolder.DEFAULT_MEDIA_FOLDER_ID)
            }
        }

    @Test
    fun createFolder_propagatesPortFailure() =
        runTest {
            folderPort.failure = IllegalStateException("disk full")
            val ex =
                assertFailsWith<IllegalStateException> {
                    createFolder("Specs", LibrarySegment.DOCUMENTS)
                }
            assertEquals("disk full", ex.message)
        }
}

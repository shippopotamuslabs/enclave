package com.browntowndev.enclave.core.infrastructure.data.mapper.library

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.library.LibrarySyncState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LibraryMappersTest {
    @Test
    fun folderRoundTrip_preservesAllFieldsAndDefaults() {
        val domain =
            LibraryFolder(
                id = "folder-1",
                name = "Research",
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 100L,
                updatedAt = 250L,
            )

        val defaultEntity = domain.toEntity()
        assertEquals("folder-1", defaultEntity.id)
        assertEquals("Research", defaultEntity.name)
        assertEquals("DOCUMENTS", defaultEntity.segment)
        assertEquals(100L, defaultEntity.createdAt)
        assertEquals(250L, defaultEntity.updatedAt)
        assertEquals(1, defaultEntity.pendingSync)
        assertFalse(defaultEntity.deleted)

        val customEntity = domain.toEntity(pendingSync = 0, deleted = true)
        assertEquals(0, customEntity.pendingSync)
        assertEquals(true, customEntity.deleted)

        assertEquals(domain, defaultEntity.toDomain())
    }

    @Test
    fun folderToDomain_unknownSegmentFallsBackToDocuments() {
        val entity =
            LibraryFolderEntity(
                id = "folder-x",
                name = "Unknown",
                segment = "FUTURE_SEGMENT",
                createdAt = 1L,
                updatedAt = 2L,
            )

        assertEquals(LibrarySegment.DOCUMENTS, entity.toDomain().segment)
    }

    @Test
    fun itemRoundTrip_preservesAllFieldsAndDefaults() {
        val domain =
            LibraryItem(
                id = "item-1",
                title = "Quarterly Report",
                mimeType = "text/html",
                sizeBytes = 4096L,
                contentHash = "sha256-deadbeef",
                segment = LibrarySegment.DOCUMENTS,
                folderId = "folder-1",
                pinnedInLibrary = true,
                pinnedToHistory = true,
                createdAt = 1_000L,
                modifiedAt = 2_000L,
                lastOpenedAt = 3_000L,
                provenance =
                    LibraryProvenance(
                        sourceKind = LibrarySourceKind.CAC,
                        chatId = ChatId("chat-1"),
                        messageId = MessageId("msg-1"),
                        sessionId = "sess-1",
                    ),
                syncState = LibrarySyncState.UPLOADED,
                localUri = "file:///item.html",
                previewUri = "file:///item.png",
                remoteUrl = "https://remote/item",
                remotePreviewUrl = "https://remote/preview",
                isInteractiveHtml = true,
                prompt = "Generate report",
                mediaType = "IMAGE",
                documentJson = """{"blocks":[]}""",
                author = "Ada",
                targetFormat = MimeType.PDF,
                extractedText = "hello world",
                stateSchemaJson = """{"version":1}""",
                schemaVersion = 1,
                schemaHash = "hash-1",
            )

        val defaultEntity = domain.toEntity()
        assertNull(defaultEntity.stagingRemoteUrl)
        assertEquals(1, defaultEntity.pendingSync)
        assertEquals(2_000L, defaultEntity.updatedAt)
        assertFalse(defaultEntity.deleted)
        assertEquals("CAC", defaultEntity.sourceKind)
        assertEquals("UPLOADED", defaultEntity.syncStatus)

        val customEntity =
            domain.toEntity(
                stagingRemoteUrl = "https://staging/item",
                pendingSync = 0,
                updatedAt = 9_999L,
                deleted = true,
            )
        assertEquals("https://staging/item", customEntity.stagingRemoteUrl)
        assertEquals(0, customEntity.pendingSync)
        assertEquals(9_999L, customEntity.updatedAt)
        assertEquals(true, customEntity.deleted)

        assertEquals(domain, customEntity.toDomain())
    }

    @Test
    fun itemToDomain_unknownEnumsFallBackSafely() {
        val entity =
            LibraryItemEntity(
                id = "item-x",
                title = "Mystery",
                mimeType = "application/octet-stream",
                segment = "UNKNOWN_SEGMENT",
                sourceKind = "UNKNOWN_SOURCE",
                syncStatus = "UNKNOWN_STATUS",
                createdAt = 1L,
                modifiedAt = 2L,
                updatedAt = 3L,
            )

        val domain = entity.toDomain()
        assertEquals(LibrarySegment.DOCUMENTS, domain.segment)
        assertEquals(LibrarySourceKind.DOCGEN, domain.provenance.sourceKind)
        assertEquals(LibrarySyncState.LOCAL_ONLY, domain.syncState)
    }
}

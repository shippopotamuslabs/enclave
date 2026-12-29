package com.browntowndev.enclave.core.infrastructure.data.mapper.library

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateEntity
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.library.LibrarySyncState

fun LibraryFolderEntity.toDomain(): LibraryFolder =
    LibraryFolder(
        id = id,
        name = name,
        segment = LibrarySegment.entries.firstOrNull { it.name == segment } ?: LibrarySegment.DOCUMENTS,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

fun LibraryFolder.toEntity(
    pendingSync: Int = 1,
    deleted: Boolean = false,
): LibraryFolderEntity =
    LibraryFolderEntity(
        id = id,
        name = name,
        segment = segment.name,
        createdAt = createdAt,
        updatedAt = updatedAt,
        pendingSync = pendingSync,
        deleted = deleted,
    )

fun LibraryItemEntity.toDomain(): LibraryItem =
    LibraryItem(
        id = id,
        title = title,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        contentHash = contentHash,
        segment = LibrarySegment.entries.firstOrNull { it.name == segment } ?: LibrarySegment.DOCUMENTS,
        folderId = folderId,
        pinnedInLibrary = pinnedInLibrary,
        pinnedToHistory = pinnedToHistory,
        createdAt = createdAt,
        modifiedAt = modifiedAt,
        lastOpenedAt = lastOpenedAt,
        provenance =
            LibraryProvenance(
                sourceKind = LibrarySourceKind.entries.firstOrNull { it.name == sourceKind } ?: LibrarySourceKind.DOCGEN,
                chatId = chatId,
                messageId = messageId,
                sessionId = sessionId,
            ),
        syncState = LibrarySyncState.fromStorageValue(syncStatus),
        localUri = localUri,
        previewUri = previewUri,
        remoteUrl = remoteUrl,
        remotePreviewUrl = remotePreviewUrl,
        isInteractiveHtml = isInteractiveHtml,
        prompt = prompt,
        mediaType = mediaType,
        documentJson = documentJson,
        author = author,
        targetFormat = targetFormat,
        extractedText = extractedText,
        stateSchemaJson = stateSchemaJson,
        schemaVersion = schemaVersion,
        schemaHash = schemaHash,
    )

fun LibraryItem.toEntity(
    stagingRemoteUrl: String? = null,
    pendingSync: Int = 1,
    updatedAt: Long = modifiedAt,
    deleted: Boolean = false,
): LibraryItemEntity =
    LibraryItemEntity(
        id = id,
        title = title,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        contentHash = contentHash,
        segment = segment.name,
        folderId = folderId,
        pinnedInLibrary = pinnedInLibrary,
        pinnedToHistory = pinnedToHistory,
        createdAt = createdAt,
        modifiedAt = modifiedAt,
        lastOpenedAt = lastOpenedAt,
        sourceKind = provenance.sourceKind.name,
        chatId = provenance.chatId,
        messageId = provenance.messageId,
        sessionId = provenance.sessionId,
        syncStatus = syncState.storageValue,
        localUri = localUri,
        previewUri = previewUri,
        remoteUrl = remoteUrl,
        remotePreviewUrl = remotePreviewUrl,
        stagingRemoteUrl = stagingRemoteUrl,
        isInteractiveHtml = isInteractiveHtml,
        prompt = prompt,
        mediaType = mediaType,
        documentJson = documentJson,
        author = author,
        targetFormat = targetFormat,
        extractedText = extractedText,
        stateSchemaJson = stateSchemaJson,
        schemaVersion = schemaVersion,
        schemaHash = schemaHash,
        pendingSync = pendingSync,
        updatedAt = updatedAt,
        deleted = deleted,
    )

/** Maps a decrypted state row to its domain record (ENC-1088). */
internal fun LibraryItemStateEntity.toStateDomain(): LibraryItemState =
    LibraryItemState(
        itemId = itemId,
        stateJson = stateJson.orEmpty(),
        updatedAtMillis = updatedAt,
    )

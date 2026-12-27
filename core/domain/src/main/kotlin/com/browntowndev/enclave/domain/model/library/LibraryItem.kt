package com.browntowndev.enclave.domain.model.library

import com.browntowndev.enclave.domain.model.artifact.MimeType

data class LibraryItem(
    val id: String,
    val title: String,
    val mimeType: String,
    val sizeBytes: Long = 0L,
    val contentHash: String? = null,
    val segment: LibrarySegment,
    val folderId: String? = null,
    val pinnedInLibrary: Boolean = false,
    val pinnedToHistory: Boolean = false,
    val createdAt: Long,
    val modifiedAt: Long,
    val lastOpenedAt: Long? = null,
    val provenance: LibraryProvenance,
    val syncState: LibrarySyncState = LibrarySyncState.LOCAL_ONLY,
    val localUri: String = "",
    val previewUri: String? = null,
    val remoteUrl: String? = null,
    val remotePreviewUrl: String? = null,
    val isInteractiveHtml: Boolean = false,
    val prompt: String? = null,
    val mediaType: String? = null,
    val documentJson: String? = null,
    val author: String? = null,
    val targetFormat: MimeType? = null,
    val extractedText: String? = null,
    val stateSchemaJson: String? = null,
    val schemaVersion: Int? = null,
    val schemaHash: String? = null,
)

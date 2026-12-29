package com.browntowndev.enclave.core.ui.component

import com.browntowndev.enclave.domain.model.library.LibraryPreviewKind
import com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy

/** Presentation icon choice for a type tile, mapped from MIME at the ViewModel boundary. */
enum class LibraryPreviewTileIcon {
    DOCUMENT,
    IMAGE,
    VIDEO,
    WEB,
    TEXT,
    AUDIO,
}

/** Maps a MIME type to its tile icon and badge label (presentation mapping, ENC-1089). */
fun libraryPreviewTileIconFor(mimeType: String): LibraryPreviewTileIcon =
    when {
        mimeType.lowercase(java.util.Locale.ROOT).startsWith("audio/") -> LibraryPreviewTileIcon.AUDIO
        else ->
            when (LibraryPreviewPolicy.kindFor(mimeType, hasSidecarPreview = false)) {
                LibraryPreviewKind.IMAGE_THUMBNAIL -> LibraryPreviewTileIcon.IMAGE
                LibraryPreviewKind.VIDEO_FRAME -> LibraryPreviewTileIcon.VIDEO
                LibraryPreviewKind.HTML_SNAPSHOT -> LibraryPreviewTileIcon.WEB
                LibraryPreviewKind.TEXT_EXCERPT -> LibraryPreviewTileIcon.TEXT
                LibraryPreviewKind.PDF_PAGE, LibraryPreviewKind.TYPE_TILE -> LibraryPreviewTileIcon.DOCUMENT
            }
    }

fun libraryPreviewBadgeLabelFor(mimeType: String): String = LibraryPreviewPolicy.badgeLabelFor(mimeType)


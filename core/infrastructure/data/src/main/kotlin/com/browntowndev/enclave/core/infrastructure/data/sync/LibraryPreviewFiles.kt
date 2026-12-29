package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy
import java.io.File

/** The one on-disk home for materialized preview PNGs, shared by both sync adapters. */
internal fun libraryPreviewFile(
    filesDir: File,
    itemId: String,
): File =
    File(
        File(filesDir, LIBRARY_PREVIEWS_DIR),
        "library_preview${LibraryPreviewPolicy.PREVIEW_ASSET_VERSION_TOKEN}$itemId.png",
    )


/**
 * Decrypted staging file for renderers that need a real file (PDFium,
 * MediaMetadataRetriever). Lives in the app cache dir and is deleted by the
 * caller in a finally block; the stored preview and primary stay encrypted.
 */
internal fun writePreviewStagingFile(
    cacheDir: File,
    prefix: String,
    bytes: ByteArray,
): File {
    val stagingDir = File(cacheDir, "library-preview-staging").apply { mkdirs() }
    val file = File(stagingDir, "$prefix-${java.util.UUID.randomUUID()}.bin")
    file.writeBytes(bytes)
    return file
}


package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi

@Immutable
data class StudioMediaUi(
    val id: String,
    val localUri: String,
    /** Ingest preview asset (ENC-1089); grids render it when present. */
    val previewUri: String? = null,
    val remoteUrl: String? = null,
    val prompt: String,
    val mediaType: AlbumMediaTypeUi,
    val createdAt: Long,
    val albumId: String? = null,
    val aspectRatio: Float? = null,
    val hasLocalFile: Boolean = false,
)

fun StudioMediaAsset.toUi(): StudioMediaUi {
    val resolvedMediaType =
        when (mediaType) {
            AlbumMediaTypeUi.VIDEO.name -> AlbumMediaTypeUi.VIDEO
            AlbumMediaTypeUi.MUSIC.name -> AlbumMediaTypeUi.MUSIC
            else -> AlbumMediaTypeUi.IMAGE
        }
    return StudioMediaUi(
        id = id,
        localUri = localUri,
        previewUri = previewUri,
        remoteUrl = remoteUrl,
        prompt = prompt,
        mediaType = resolvedMediaType,
        createdAt = createdAt,
        albumId = albumId,
        hasLocalFile = localUri.hasLocalMediaFile(),
    )
}

val StudioMediaUi.bestUri: Any? get() = if (hasLocalFile) localUri else remoteUrl

/**
 * True while the bytes for a cloud-synced item still have to be downloaded + decrypted locally
 * (the row arrived as metadata pointing at the remote URL, no local file yet). Drives the gallery
 * download spinner. Flips to false automatically once [MediaCloudDownloadWorker] materializes the
 * file and the row re-emits with a `file://` [localUri].
 */
val StudioMediaUi.isAwaitingDownload: Boolean get() {
    if (remoteUrl.isNullOrBlank()) return false
    if (localUri.startsWith("content://")) return false
    val path = localUri.replace("file://", "")
    if (path.isBlank() || path.startsWith("http")) return true
    return !hasLocalFile
}

private fun String.hasLocalMediaFile(): Boolean {
    if (startsWith("content://")) return true
    val path = replace("file://", "")
    if (path.isBlank() || path.startsWith("http")) return false
    return java.io.File(path).exists()
}

internal fun StudioMediaUi.effectiveLocalUri(): String {
    val best = bestUri
    return if (best is String) best else localUri
}

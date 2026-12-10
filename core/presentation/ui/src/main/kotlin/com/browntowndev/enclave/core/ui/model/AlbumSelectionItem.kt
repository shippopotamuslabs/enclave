package com.browntowndev.enclave.core.ui.model

import androidx.compose.runtime.Immutable

@Immutable
data class AlbumSelectionItem(
    val id: String,
    val name: String,
    val itemCount: Int,
    val coverUri: String? = null,
    val coverMediaType: AlbumMediaTypeUi? = null,
)

/** Presentation mirror of cover media kinds (ENC-231); mapped at the feature boundary. */
enum class AlbumMediaTypeUi {
    IMAGE,
    VIDEO,
    MUSIC,
}

package com.browntowndev.enclave.domain.model.library

data class LibraryFolder(
    val id: String,
    val name: String,
    val segment: LibrarySegment,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object {
        const val DEFAULT_MEDIA_FOLDER_ID: String = "default"
    }
}

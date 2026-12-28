package com.browntowndev.enclave.domain.model.library

enum class LibrarySyncState(
    val storageValue: String,
) {
    LOCAL_ONLY("LOCAL_ONLY"),
    PENDING_UPLOAD("PENDING_UPLOAD"),
    UPLOADED("UPLOADED"),
    FAILED("FAILED"),
    DELETED("DELETED"),
    ;

    companion object {
        fun fromStorageValue(value: String): LibrarySyncState =
            entries.firstOrNull { it.storageValue == value } ?: LOCAL_ONLY
    }
}

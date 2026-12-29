package com.browntowndev.enclave.domain.model.library

/**
 * Persisted interactive state for one living HTML Library item (ENC-1088):
 * one JSON object keyed by the LibraryItem id, stored outside the HTML file
 * so regenerating content keeps the state. Last write wins by [updatedAtMillis].
 */
data class LibraryItemState(
    val itemId: String,
    val stateJson: String,
    val updatedAtMillis: Long,
)

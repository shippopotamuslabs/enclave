package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Persisted interactive state for one living HTML Library item (ENC-1088).
 * Keyed by the owning LibraryItem id so regenerating the HTML file keeps the
 * state. [stateJson] is field-encrypted at rest like other Library fields.
 */
@Entity(tableName = "library_item_states")
data class LibraryItemStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "library_item_id")
    val itemId: String,
    @ColumnInfo(name = "state_json")
    val stateJson: String? = null,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = 0L,
    @ColumnInfo(name = "pending_sync")
    val pendingSync: Int = 1,
    @ColumnInfo(name = "sync_status")
    val syncStatus: String = "LOCAL_ONLY",
    @ColumnInfo(name = "deleted")
    val deleted: Int = 0,
)

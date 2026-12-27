package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "library_folders",
    indices = [
        Index("segment"),
    ],
)
data class LibraryFolderEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val segment: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "pending_sync")
    val pendingSync: Int = 0,
    val deleted: Boolean = false,
)

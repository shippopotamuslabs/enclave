package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.flow.Flow

interface LibraryFolderPort {
    fun observeFolders(segment: LibrarySegment): Flow<List<LibraryFolder>>

    fun observeAllFolders(): Flow<List<LibraryFolder>>

    suspend fun getFolderById(id: String): LibraryFolder?

    suspend fun createFolder(
        name: String,
        segment: LibrarySegment,
    ): LibraryFolder

    suspend fun renameFolder(
        id: String,
        name: String,
    )

    suspend fun deleteFolder(id: String)
}

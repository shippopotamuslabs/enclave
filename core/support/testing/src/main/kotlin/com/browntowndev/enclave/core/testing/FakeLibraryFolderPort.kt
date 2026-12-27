package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryFolderPort
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeLibraryFolderPort(
    private val nowMillis: () -> Long = { 1_000L },
) : LibraryFolderPort {
    private val foldersFlow = MutableStateFlow<List<LibraryFolder>>(emptyList())
    private var nextId = 1

    var failure: Throwable? = null
    var onFolderDeleted: ((String) -> Unit)? = null

    fun seed(vararg folders: LibraryFolder) {
        foldersFlow.value = folders.toList()
    }

    fun snapshot(): List<LibraryFolder> = foldersFlow.value

    fun clear() {
        foldersFlow.value = emptyList()
        failure = null
        nextId = 1
    }

    override fun observeFolders(segment: LibrarySegment): Flow<List<LibraryFolder>> =
        foldersFlow.map { list -> list.filter { it.segment == segment }.sortedBy { it.name } }

    override fun observeAllFolders(): Flow<List<LibraryFolder>> =
        foldersFlow.map { list -> list.sortedBy { it.name } }

    override suspend fun getFolderById(id: String): LibraryFolder? {
        failure?.let { throw it }
        return foldersFlow.value.firstOrNull { it.id == id }
    }

    override suspend fun createFolder(
        name: String,
        segment: LibrarySegment,
    ): LibraryFolder {
        failure?.let { throw it }
        val now = nowMillis()
        val folder =
            LibraryFolder(
                id = "folder-${nextId++}",
                name = name,
                segment = segment,
                createdAt = now,
                updatedAt = now,
            )
        foldersFlow.value = foldersFlow.value + folder
        return folder
    }

    override suspend fun renameFolder(
        id: String,
        name: String,
    ) {
        failure?.let { throw it }
        val now = nowMillis()
        foldersFlow.value =
            foldersFlow.value.map { folder ->
                if (folder.id == id) folder.copy(name = name, updatedAt = now) else folder
            }
    }

    override suspend fun deleteFolder(id: String) {
        failure?.let { throw it }
        foldersFlow.value = foldersFlow.value.filterNot { it.id == id }
        onFolderDeleted?.invoke(id)
    }
}

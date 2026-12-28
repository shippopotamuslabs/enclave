package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryFolderPort
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveLibraryFoldersUseCase
    @Inject
    constructor(
        private val folderPort: LibraryFolderPort,
    ) {
        operator fun invoke(segment: LibrarySegment): Flow<List<LibraryFolder>> = folderPort.observeFolders(segment)
    }

class CreateLibraryFolderUseCase
    @Inject
    constructor(
        private val folderPort: LibraryFolderPort,
    ) {
        suspend operator fun invoke(
            name: String,
            segment: LibrarySegment,
        ): LibraryFolder {
            val trimmed = name.trim()
            require(trimmed.isNotEmpty()) { "Folder name must not be blank" }
            return folderPort.createFolder(trimmed, segment)
        }
    }

class RenameLibraryFolderUseCase
    @Inject
    constructor(
        private val folderPort: LibraryFolderPort,
    ) {
        suspend operator fun invoke(
            folderId: String,
            newName: String,
        ) {
            require(folderId != LibraryFolder.DEFAULT_MEDIA_FOLDER_ID) {
                "Default media folder cannot be renamed"
            }
            val trimmed = newName.trim()
            require(trimmed.isNotEmpty()) { "Folder name must not be blank" }
            folderPort.renameFolder(folderId, trimmed)
        }
    }

class DeleteLibraryFolderUseCase
    @Inject
    constructor(
        private val folderPort: LibraryFolderPort,
    ) {
        suspend operator fun invoke(folderId: String) {
            require(folderId != LibraryFolder.DEFAULT_MEDIA_FOLDER_ID) {
                "Default media folder cannot be deleted"
            }
            folderPort.deleteFolder(folderId)
        }
    }

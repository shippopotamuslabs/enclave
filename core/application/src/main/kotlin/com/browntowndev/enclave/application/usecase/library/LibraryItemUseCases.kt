package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryFolderPort
import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryPinTarget
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

private fun normalizeFolderId(
    segment: LibrarySegment,
    folderId: String?,
): String? =
    if (segment == LibrarySegment.MEDIA && folderId == LibraryFolder.DEFAULT_MEDIA_FOLDER_ID) {
        null
    } else {
        folderId
    }

class ObserveLibraryItemsUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        operator fun invoke(segment: LibrarySegment): Flow<List<LibraryItem>> = itemPort.observeItems(segment)
    }

class ObserveAllLibraryItemsUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        operator fun invoke(): Flow<List<LibraryItem>> = itemPort.observeAllItems()
    }

class ObserveLibraryItemsInFolderUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        operator fun invoke(
            segment: LibrarySegment,
            folderId: String?,
        ): Flow<List<LibraryItem>> =
            itemPort.observeItemsInFolder(
                segment = segment,
                folderId = normalizeFolderId(segment, folderId),
            )
    }

class GetLibraryItemByIdUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        suspend operator fun invoke(itemId: String): LibraryItem? = itemPort.getItemById(itemId)
    }

class MoveLibraryItemsToFolderUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val folderPort: LibraryFolderPort,
    ) {
        suspend operator fun invoke(
            itemIds: List<String>,
            segment: LibrarySegment,
            targetFolderId: String?,
        ) {
            if (itemIds.isEmpty()) return
            val normalizedTarget = normalizeFolderId(segment, targetFolderId)
            if (normalizedTarget != null) {
                val folder =
                    requireNotNull(folderPort.getFolderById(normalizedTarget)) {
                        "Target folder $normalizedTarget not found"
                    }
                require(folder.segment == segment) {
                    "Cannot move $segment items into ${folder.segment} folder"
                }
            }
            itemPort.moveItemsToFolder(itemIds, normalizedTarget)
        }
    }

class SetLibraryItemPinnedUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        suspend operator fun invoke(
            itemId: String,
            pinned: Boolean,
        ) {
            itemPort.setPinned(itemId = itemId, target = LibraryPinTarget.LIBRARY, pinned = pinned)
        }
    }

class SetLibraryItemPinnedToHistoryUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        suspend operator fun invoke(
            itemId: String,
            pinned: Boolean,
        ) {
            itemPort.setPinned(itemId = itemId, target = LibraryPinTarget.HISTORY, pinned = pinned)
        }
    }

class RecordLibraryItemOpenedUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val clock: Clock,
    ) {
        suspend operator fun invoke(itemId: String) {
            itemPort.recordItemOpened(itemId, clock.currentTimeMillis())
        }
    }

class DeleteLibraryItemsUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        suspend operator fun invoke(itemIds: List<String>) {
            if (itemIds.isEmpty()) return
            itemPort.deleteItems(itemIds)
        }
    }

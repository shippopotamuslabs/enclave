package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import javax.inject.Inject

/** Reads the decrypted primary bytes of one Library item for the viewer (ENC-1088). */
class ReadLibraryItemBytesUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val cloudSyncPort: LibraryBlobUploadSyncPort,
    ) {
        suspend operator fun invoke(itemId: String): ByteArray? {
            val item = itemPort.getItemById(itemId) ?: return null
            if (item.localUri.isBlank()) return null
            return cloudSyncPort.readLocalFileBytes(item.localUri)
        }
    }

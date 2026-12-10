package com.browntowndev.enclave.application.port.media

import com.browntowndev.enclave.domain.model.media.MediaFileReadResult

interface ImageAttachmentStoragePort {
    suspend fun stageImage(sourceUri: String): String

    /** Decrypt-on-read for a staged chat image; legacy plaintext migrates in place. */
    suspend fun readImageBytes(sourceUri: String): MediaFileReadResult
}

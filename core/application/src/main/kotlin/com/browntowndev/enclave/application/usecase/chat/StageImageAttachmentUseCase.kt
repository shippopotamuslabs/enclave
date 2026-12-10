package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.media.ImageAttachmentStoragePort
import javax.inject.Inject

open class StageImageAttachmentUseCase
    @Inject
    constructor(
        private val imageAttachmentStoragePort: ImageAttachmentStoragePort,
    ) {
        open suspend operator fun invoke(sourceUri: String): String = imageAttachmentStoragePort.stageImage(sourceUri)
    }

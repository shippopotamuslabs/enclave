package com.browntowndev.enclave.core.infrastructure.data.download

class DownloadWorkPayloadTooLargeException(
    val fileSpecCount: Int,
    cause: Throwable? = null,
) : IllegalArgumentException(
        "Download work payload exceeds WorkManager size limit for $fileSpecCount file specs",
        cause,
    )

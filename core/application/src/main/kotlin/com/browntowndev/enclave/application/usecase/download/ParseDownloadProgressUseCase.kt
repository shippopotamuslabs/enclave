package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.application.port.download.DownloadProgressParserPort
import javax.inject.Inject

class ParseDownloadProgressUseCase
    @Inject
    constructor(
        private val port: DownloadProgressParserPort,
    ) {
        suspend operator fun invoke(currentDownloads: List<FileProgress>): DownloadProgressUpdate? = port.parseProgress(currentDownloads)
    }

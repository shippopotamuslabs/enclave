package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.download.DownloadProgressParserPort
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.FileProgress

/** Configurable [DownloadProgressParserPort] fake (ENC-266). */
class FakeDownloadProgressParserPort : DownloadProgressParserPort {
    var result: DownloadProgressUpdate? = null
    val parseCalls = mutableListOf<List<FileProgress>>()

    override suspend fun parseProgress(currentDownloads: List<FileProgress>): DownloadProgressUpdate? {
        parseCalls += currentDownloads
        return result
    }
}

package com.browntowndev.enclave.domain.model.error

/**
 * Translated file-download failure raised by the download adapter at the
 * [com.browntowndev.enclave.application.port.download.FileDownloaderPort]
 * boundary (ENC-263). Wraps OkHttp/IO failures; the original throwable is
 * preserved as [cause] so callers can still classify timeout/reset causes
 * without depending on java.io types.
 */
class FileDownloadException(
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

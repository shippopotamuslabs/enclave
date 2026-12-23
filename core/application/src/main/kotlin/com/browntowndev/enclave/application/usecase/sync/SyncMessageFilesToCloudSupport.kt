package com.browntowndev.enclave.application.usecase.sync


/** Whether the file has neither content, a remote URL, nor a staged blob to reuse. */
internal fun isUnuploadable(file: com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload): Boolean =
    file.content.isBlank() && !file.hasRemoteUrl && file.stagingRemoteUrl == null

/** Whether the file ended with neither local content uploaded nor a remote URL. */
internal fun isNothingToUpload(file: com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload): Boolean =
    file.content.isBlank() && !file.hasRemoteUrl

/** Decodes `BASE64:`-prefixed content, or takes the raw UTF-8 bytes otherwise. */
internal fun decodeContent(content: String): ByteArray =
    if (content.startsWith("BASE64:")) {
        java.util.Base64
            .getMimeDecoder()
            .decode(content.substring(7))
    } else {
        content.toByteArray(Charsets.UTF_8)
    }

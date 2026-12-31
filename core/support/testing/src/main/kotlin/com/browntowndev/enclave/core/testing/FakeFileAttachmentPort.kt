package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.media.FileAttachmentMetadata
import com.browntowndev.enclave.application.port.media.FileAttachmentPort

/** Recording [FileAttachmentPort] fake (ENC-28): per-URI canned metadata/bytes. */
class FakeFileAttachmentPort : FileAttachmentPort {
    val readFileContentCalls = mutableListOf<String>()
    val readBytesCalls = mutableListOf<String>()

    var metadataByUri = mutableMapOf<String, FileAttachmentMetadata>()
    var bytesByUri = mutableMapOf<String, ByteArray>()

    override suspend fun readFileContent(uri: String): FileAttachmentMetadata {
        readFileContentCalls += uri
        return metadataByUri[uri] ?: error("FakeFileAttachmentPort: no metadata stubbed for $uri")
    }

    override suspend fun readBytes(uri: String): ByteArray {
        readBytesCalls += uri
        return bytesByUri[uri] ?: ByteArray(0)
    }
}

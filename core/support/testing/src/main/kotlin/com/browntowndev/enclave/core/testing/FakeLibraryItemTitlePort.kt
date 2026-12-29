package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryItemTitlePort

/** Configurable [LibraryItemTitlePort] fake (ENC-1091). */
class FakeLibraryItemTitlePort(
    var title: String? = null,
) : LibraryItemTitlePort {
    override fun titleFor(
        bytes: ByteArray,
        mimeType: String,
        fileName: String,
    ): String? = title
}

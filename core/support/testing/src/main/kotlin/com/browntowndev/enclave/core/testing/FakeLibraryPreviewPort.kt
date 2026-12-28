package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryPreviewOutcome
import com.browntowndev.enclave.application.port.repository.LibraryPreviewPort
import com.browntowndev.enclave.application.port.repository.LibraryPreviewRequest

/** Test fake for [LibraryPreviewPort] (ENC-1089): records requests, plays a canned outcome. */
class FakeLibraryPreviewPort : LibraryPreviewPort {
    val requests: MutableList<LibraryPreviewRequest> = mutableListOf()

    var outcome: LibraryPreviewOutcome = LibraryPreviewOutcome.TypeTile

    var failure: Throwable? = null

    override suspend fun generatePreview(request: LibraryPreviewRequest): LibraryPreviewOutcome {
        requests += request
        failure?.let { throw it }
        return outcome
    }
}

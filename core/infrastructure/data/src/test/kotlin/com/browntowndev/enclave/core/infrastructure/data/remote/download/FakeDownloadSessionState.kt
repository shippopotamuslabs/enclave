package com.browntowndev.enclave.core.infrastructure.data.remote.download

import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionState
import java.util.UUID

/**
 * In-memory [DownloadSessionState] with the same staleness rule as
 * [com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionManager].
 */
class FakeDownloadSessionState : DownloadSessionState {
    var currentSessionId: String? = null

    fun createNewSession(): String {
        val newId = UUID.randomUUID().toString()
        currentSessionId = newId
        return newId
    }

    override fun isSessionStale(workSessionId: String?): Boolean {
        if (workSessionId == null) return true
        val current = currentSessionId ?: return true
        return workSessionId != current
    }
}

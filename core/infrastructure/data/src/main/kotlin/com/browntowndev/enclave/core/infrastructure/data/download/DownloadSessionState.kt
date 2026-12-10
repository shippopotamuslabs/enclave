package com.browntowndev.enclave.core.infrastructure.data.download

/**
 * Session-staleness check used by [WorkProgressParser].
 *
 * [DownloadSessionManager] is the on-device implementation. Tests supply a map-backed fake
 * so the parser does not open SharedPreferences.
 */
interface DownloadSessionState {
    fun isSessionStale(workSessionId: String?): Boolean
}

package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.media.TtsPlaybackRegistryPort
import com.browntowndev.enclave.application.port.media.TtsPlaybackRequest
import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ConcurrentHashMap

/** In-memory [TtsPlaybackRegistryPort] fake (ENC-266) mirroring register/resolve/status semantics. */
class FakeTtsPlaybackRegistryPort : TtsPlaybackRegistryPort {
    private val requests = ConcurrentHashMap<String, TtsPlaybackRequest>()
    private val statuses = ConcurrentHashMap<String, MutableStateFlow<TtsPlaybackStatus>>()

    override fun register(request: TtsPlaybackRequest): String {
        requests[request.requestId] = request
        statuses.getOrPut(request.requestId) { MutableStateFlow(TtsPlaybackStatus.Initializing) }
        return request.requestId
    }

    override fun resolve(requestId: String): TtsPlaybackRequest? = requests[requestId]

    override fun observeStatus(requestId: String): Flow<TtsPlaybackStatus>? = statuses[requestId]

    override fun publishStatus(
        requestId: String,
        status: TtsPlaybackStatus,
    ): Boolean {
        val flow = statuses[requestId] ?: return false
        flow.value = status
        return true
    }

    override fun remove(requestId: String): Boolean {
        statuses.remove(requestId)
        return requests.remove(requestId) != null
    }

    override fun clear() {
        requests.clear()
        statuses.clear()
    }
}

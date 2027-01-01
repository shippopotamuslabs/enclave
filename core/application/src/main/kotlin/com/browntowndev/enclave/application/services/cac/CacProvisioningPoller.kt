package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.delay

/**
 * The initial synchronous provisioning poll for a fresh binding (ENC-973):
 * refreshes the stored binding from folded daemon state until the session
 * leaves PROVISIONING or the poll budget expires. On expiry the binding
 * stays PROVISIONING; continuation passes to background progress polling
 * and the status tool. Extracted from [CacSessionLifecycleService] so the
 * lifecycle surface stays under the LargeClass threshold; cadence and
 * timeout values still come from the service's poll providers.
 */
internal class CacProvisioningPoller(
    private val bindingStore: CacChatBindingStorePort,
    private val cacSessionPort: CacSessionPort,
    private val updateIfWritable: suspend (String, (CacChatBinding) -> CacChatBinding) -> CacChatBinding?,
    private val pollIntervalMs: () -> Long,
    private val pollTimeoutMs: () -> Long,
    private val nowMillis: () -> Long,
) {
    /** Fetches folded state; SessionGone is returned as failure. Other failures propagate. */
    suspend fun fetchState(binding: CacChatBinding): Result<CacSessionState> =
        try {
            Result.success(cacSessionPort.getState(binding.sessionId))
        } catch (error: CacRemoteException.SessionGone) {
            Result.failure(error)
        }

    suspend fun poll(initial: CacChatBinding): CacChatBinding {
        var binding = initial
        var attempts = 0
        val maxPolls = maxPolls()
        while (attempts < maxPolls && binding.status == CacSessionStatus.PROVISIONING) {
            // A stop that lands while provisioning wins over the poll
            // (ENC-384 review): re-read the store each iteration and
            // never resurrect a binding that became terminal or
            // tombstoned meanwhile.
            val current = bindingStore.get(binding.chatId)
            if (current == null || current.pendingStop || current.status.isTerminal) return current ?: binding
            attempts++
            val state = fetchState(binding).getOrNull()
            if (state == null) {
                val stopped = binding.copy(status = CacSessionStatus.STOPPED, updatedAtEpochMs = nowMillis())
                bindingStore.upsert(stopped)
                return stopped
            }
            val refreshed =
                updateIfWritable(binding.chatId) { current ->
                    current.refreshedFrom(state, nowMillis())
                }
            if (refreshed == null) return bindingStore.get(binding.chatId) ?: binding
            binding = refreshed
            if (binding.status == CacSessionStatus.PROVISIONING && attempts < maxPolls) {
                delay(pollIntervalMs())
            }
        }
        return binding
    }

    private fun maxPolls(): Int {
        val polls = pollTimeoutMs() / pollIntervalMs()
        return if (polls >= 1L) polls.toInt() else 1
    }
}

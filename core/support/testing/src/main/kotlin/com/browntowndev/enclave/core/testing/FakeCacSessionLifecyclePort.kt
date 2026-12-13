package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacPendingStopOutcome
import com.browntowndev.enclave.domain.model.cac.CacReattachOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * In-memory [CacSessionLifecyclePort] fake for downstream CAC tickets.
 * Bindings live in a map; [reattach] returns [reattachOutcome] when seeded,
 * otherwise an active outcome built from the stored binding.
 */
class FakeCacSessionLifecyclePort : CacSessionLifecyclePort {
    private val bindingsFlow = MutableStateFlow<Map<String, CacChatBinding>>(emptyMap())

    val calls = mutableListOf<String>()

    var reattachOutcome: CacReattachOutcome? = null

    var onChatDeletedFailure: CacRemoteException? = null

    var completeAndStopFailure: CacRemoteException? = null

    var createAndBindFailure: CacRemoteException? = null

    var pendingStopOutcome: CacPendingStopOutcome = CacPendingStopOutcome.Cleared

    var nextSessionNumber = 1

    fun seed(binding: CacChatBinding) {
        bindingsFlow.value = bindingsFlow.value + (binding.chatId to binding)
    }

    fun binding(chatId: String): CacChatBinding? = bindingsFlow.value[chatId]

    override suspend fun createAndBind(
        chatId: String,
        environment: String?,
        project: String?,
    ): CacChatBinding {
        calls += "createAndBind:$chatId"
        createAndBindFailure?.let { throw it }
        val binding =
            CacChatBinding(
                chatId = chatId,
                sessionId = "fake-session-" + nextSessionNumber++,
                daemonUrl = "https://daemon.example.com/mcp",
                environment = environment?.takeIf { it.isNotBlank() } ?: "default",
                project = project?.takeIf { it.isNotBlank() } ?: "default",
                status = CacSessionStatus.RUNNING,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 1L,
                workdir = "/workspace",
            )
        seed(binding)
        return binding
    }

    override suspend fun reattach(chatId: String): CacReattachOutcome {
        calls += "reattach:$chatId"
        reattachOutcome?.let { return it }
        val binding = binding(chatId) ?: return CacReattachOutcome.NoBinding
        return CacReattachOutcome.Active(
            binding = binding,
            state =
                CacSessionState(
                    sessionId = binding.sessionId,
                    status = binding.status,
                    environment = binding.environment,
                    project = binding.project,
                ),
        )
    }

    override suspend fun completeAndStop(
        chatId: String,
        summary: String?,
    ) {
        calls += "completeAndStop:$chatId"
        completeAndStopFailure?.let { throw it }
        updateStatus(chatId, CacSessionStatus.DONE)
    }

    override suspend fun failAndStop(
        chatId: String,
        error: String?,
    ) {
        calls += "failAndStop:$chatId"
        updateStatus(chatId, CacSessionStatus.FAILED)
    }

    override suspend fun stop(chatId: String) {
        calls += "stop:$chatId"
        updateStatus(chatId, CacSessionStatus.STOPPED)
    }

    override suspend fun onChatDeleted(chatId: String) {
        calls += "onChatDeleted:$chatId"
        onChatDeletedFailure?.let { throw it }
        bindingsFlow.value = bindingsFlow.value - chatId
    }

    override suspend fun stopAllBoundSessions() {
        calls += "stopAllBoundSessions"
        bindingsFlow.value = emptyMap()
    }

    override suspend fun processPendingStop(chatId: String): CacPendingStopOutcome {
        calls += "processPendingStop:$chatId"
        return pendingStopOutcome
    }

    override fun observeBinding(chatId: String): Flow<CacChatBinding?> = bindingsFlow.map { it[chatId] }

    private fun updateStatus(
        chatId: String,
        status: CacSessionStatus,
    ) {
        val existing = binding(chatId) ?: return
        seed(existing.copy(status = status))
    }
}

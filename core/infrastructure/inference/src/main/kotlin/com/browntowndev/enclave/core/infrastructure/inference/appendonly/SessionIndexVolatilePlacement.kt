package com.browntowndev.enclave.core.infrastructure.inference.appendonly

import com.browntowndev.enclave.core.infrastructure.inference.EngineInternalMessageMapper
import com.browntowndev.enclave.core.infrastructure.inference.openai.PreRetrievalContextSidecar
import com.browntowndev.enclave.core.infrastructure.inference.wire.hasToolCallMetadata
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.appendonly.FrozenSidecarSnapshot
import com.browntowndev.enclave.domain.model.inference.appendonly.ResolvedSidecar
import com.browntowndev.enclave.domain.model.inference.appendonly.SidecarMarker

/**
 * Session-index sidecar placement for providers that map [AgentLoopMessage] rows directly
 * (Anthropic, Google) instead of OpenAI mapped chat-completion indices.
 */
internal object SessionIndexVolatilePlacement {
    fun resolvePreRetrievalInsertIndex(sessionMessages: List<AgentLoopMessage>): Int? {
        val userSessionIndex =
            sessionMessages.indexOfLast { message ->
                message.role == Role.USER && !message.hasToolCallMetadata()
            }
        return userSessionIndex.takeIf { it >= 0 }
    }

    fun resolveTailInsertIndex(sessionMessages: List<AgentLoopMessage>): Int {
        if (sessionMessages.isEmpty()) return 0
        return sessionMessages.indices.lastOrNull { index ->
            !EngineInternalMessageMapper.isEngineInternalMessage(sessionMessages[index].metadataJson)
        } ?: 0
    }

    fun sidecarMarkersForSessionIndex(
        sessionIndex: Int,
        frozenSidecars: List<FrozenSidecarSnapshot>,
        preRetrievalSidecar: ResolvedSidecar?,
        preRetrievalInsertIndex: Int?,
        liveSidecar: ResolvedSidecar?,
        tailInsertIndex: Int,
    ): List<SidecarMarker> =
        buildList {
            frozenSidecars
                .filter { it.mappedInsertIndex == sessionIndex }
                .forEach { snapshot ->
                    add(SidecarMarker(markerId = snapshot.markerId, body = snapshot.text))
                }
            if (
                preRetrievalSidecar != null &&
                preRetrievalInsertIndex != null &&
                sessionIndex == preRetrievalInsertIndex
            ) {
                add(
                    SidecarMarker(
                        markerId = preRetrievalSidecar.markerId,
                        body = preRetrievalSidecar.text,
                    ),
                )
            }
            if (liveSidecar != null && sessionIndex == tailInsertIndex) {
                add(SidecarMarker(markerId = liveSidecar.markerId, body = liveSidecar.text))
            }
        }
}

internal fun ProviderAppendOnlyContextFactory.ensureAppendOnlyContext(
    current: ProviderAppendOnlyContext?,
    onLogCleared: (String) -> Unit,
): ProviderAppendOnlyContext =
    current ?: ProviderAppendOnlyContextFactory.create(onLogCleared = onLogCleared)

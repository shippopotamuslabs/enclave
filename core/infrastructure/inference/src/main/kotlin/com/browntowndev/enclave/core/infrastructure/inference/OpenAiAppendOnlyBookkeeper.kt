package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.appendonly.ResolvedSidecar
import com.browntowndev.enclave.domain.model.inference.appendonly.SidecarMarkerFactory
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.OpenAiCompatibleVolatilePlacement
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toAppendOnlySyncMessages
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toToolsFingerprint
import com.browntowndev.enclave.core.infrastructure.inference.openai.PreRetrievalContextSidecar
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheSidecarDiagnostics
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.SidecarWireCapture
import com.browntowndev.enclave.core.infrastructure.inference.wire.toMetadataJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Append-only context opened for this turn, plus the sidecar resolved for the wire. */
internal data class AppendOnlySync(
    val appendOnly: ProviderAppendOnlyContext,
    val wireSidecar: ResolvedSidecar?,
)

/** Sidecar insert indices in the Chat Completions body and the Responses segments. */
internal data class InsertIndices(
    val tail: Int,
    val responseTail: Int,
    val preRetrieval: Int?,
    val responsePreRetrieval: Int?,
)

/**
 * Per-turn append-only bookkeeping against [OpenAiAppendOnlySession]: syncing the transcript,
 * resolving sidecar insert indices, freezing sidecars, and capturing wire state for diagnostics.
 */
internal class OpenAiAppendOnlyBookkeeper(
    private val appendOnlySession: OpenAiAppendOnlySession,
) {
    /** Append-only sync: open the per-chat context, pin the stable prefix, replay the transcript. */
    fun sync(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        availableTools: List<ToolDefinition>,
        options: GenerationOptions,
        contextSidecars: String?,
    ): AppendOnlySync {
        val appendOnly = appendOnlySession.ensureAppendOnlyContext(options.chatId)
        appendOnly.ensureStablePrefix(
            systemPrompt = systemPrompt,
            toolsFingerprint = availableTools.toToolsFingerprint(),
        )
        appendOnly.syncMessages(
            sessionMessages.toAppendOnlySyncMessages(),
            transcriptRevision = options.transcriptRevision,
        )
        val wireSidecar = appendOnly.resolveContextSidecarsForWire(contextSidecars)
        return AppendOnlySync(appendOnly = appendOnly, wireSidecar = wireSidecar)
    }

    /** Insert-index resolution for sidecars in both the chat body and the Responses segments. */
    fun resolveInsertIndices(
        sessionMessages: List<AgentLoopMessage>,
        chatSessionIndexToMappedIndex: IntArray,
        responseSessionIndexToMappedIndex: IntArray,
    ): InsertIndices =
        InsertIndices(
            tail =
                resolveTailMappedInsertIndex(
                    sessionMessages = sessionMessages,
                    sessionIndexToMappedIndex = chatSessionIndexToMappedIndex,
                ),
            responseTail =
                resolveTailMappedInsertIndex(
                    sessionMessages = sessionMessages,
                    sessionIndexToMappedIndex = responseSessionIndexToMappedIndex,
                ),
            preRetrieval =
                resolvePreRetrievalMappedInsertIndex(
                    sessionMessages = sessionMessages,
                    sessionIndexToMappedIndex = chatSessionIndexToMappedIndex,
                ),
            responsePreRetrieval =
                resolvePreRetrievalMappedInsertIndex(
                    sessionMessages = sessionMessages,
                    sessionIndexToMappedIndex = responseSessionIndexToMappedIndex,
                ),
        )

    /** Sidecar freeze: pin this turn's pre-retrieval sidecar, or surface it live when not frozen. */
    fun freezePreRetrievalSidecar(
        appendOnly: ProviderAppendOnlyContext,
        options: GenerationOptions,
        preRetrievalInsertIndex: Int?,
    ): ResolvedSidecar? {
        val preRetrievalSidecarText =
            options.volatileTurnContext
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let(PreRetrievalContextSidecar::format)
        val preRetrievalSidecarMarker =
            preRetrievalSidecarText?.let { SidecarMarkerFactory.newMarker(it) }
        if (
            preRetrievalSidecarMarker != null &&
            preRetrievalInsertIndex != null &&
            !appendOnly.hasFrozenPreRetrievalSidecar()
        ) {
            appendOnly.endTurnFreezeSidecar(
                sidecarText = preRetrievalSidecarText,
                markerId = preRetrievalSidecarMarker.markerId,
                mappedInsertIndex = preRetrievalInsertIndex,
            )
        }
        return if (
            appendOnly.hasFrozenPreRetrievalSidecar() ||
            preRetrievalSidecarMarker == null ||
            preRetrievalSidecarText == null
        ) {
            null
        } else {
            ResolvedSidecar(
                text = preRetrievalSidecarText,
                markerId = preRetrievalSidecarMarker.markerId,
            )
        }
    }

    fun captureWireState(
        appendOnly: ProviderAppendOnlyContext,
        wireSidecar: ResolvedSidecar?,
        livePreRetrievalSidecarText: String?,
        tailInsertIndex: Int,
        mappedBodySize: Int,
    ): SidecarWireCapture {
        val frozenOnWire =
            appendOnly.frozenSidecarsForWireReplay().map { snapshot ->
                PromptCacheSidecarDiagnostics.slotFrom(
                    mappedInsertIndex = snapshot.mappedInsertIndex,
                    text = snapshot.text,
                )
            }
        return SidecarWireCapture(
            frozenOnWire = frozenOnWire,
            liveSidecarText = wireSidecar?.text,
            preRetrievalSidecarText = livePreRetrievalSidecarText,
            tailInsertIndex = tailInsertIndex,
            mappedBodySize = mappedBodySize,
            frozenAfterFreezeCount = appendOnly.frozenSidecarsForWireReplay().size,
        )
    }

    fun finalizeSidecarFreeze(
        appendOnly: ProviderAppendOnlyContext,
        wireSidecar: ResolvedSidecar?,
        tailInsertIndex: Int,
        sidecarWireCapture: SidecarWireCapture,
    ): SidecarWireCapture {
        if (wireSidecar != null) {
            appendOnly.endTurnFreezeSidecar(
                sidecarText = wireSidecar.text,
                markerId = wireSidecar.markerId,
                mappedInsertIndex = tailInsertIndex,
            )
        }
        return sidecarWireCapture.copy(
            frozenAfterFreezeCount = appendOnly.frozenSidecarsForWireReplay().size,
        )
    }

    /**
     * Live tail anchor: last session message that maps to provider history, excluding engine-internal
     * payloads (tool budget, nudges) that would shift the sidecar away from the tool-result tail.
     */
    private fun resolvePreRetrievalMappedInsertIndex(
        sessionMessages: List<AgentLoopMessage>,
        sessionIndexToMappedIndex: IntArray,
    ): Int? {
        val userSessionIndex =
            sessionMessages.indexOfLast { message ->
                message.role == Role.USER && !message.metadataJson.isToolCallMetadata()
            }
        if (userSessionIndex < 0) return null
        return sessionIndexToMappedIndex.getOrNull(userSessionIndex)?.takeIf { it >= 0 }
    }

    private fun resolveTailMappedInsertIndex(
        sessionMessages: List<AgentLoopMessage>,
        sessionIndexToMappedIndex: IntArray,
    ): Int {
        if (sessionMessages.isEmpty()) return 0
        val anchorSessionIndex =
            sessionMessages.indices.lastOrNull { index ->
                !EngineInternalMessageMapper.isEngineInternalMessage(sessionMessages[index].metadataJson)
            } ?: 0
        val mappedIndex = sessionIndexToMappedIndex.getOrNull(anchorSessionIndex) ?: -1
        if (mappedIndex >= 0) {
            val isToolResult = sessionMessages.getOrNull(anchorSessionIndex)?.metadataJson?.isToolCallMetadata() == true
            return OpenAiCompatibleVolatilePlacement.tailMappedInsertIndex(
                mappedBodySize = mappedIndex + 1,
                isToolResult = isToolResult,
            )
        }
        val lastMappedIndex = sessionIndexToMappedIndex.lastOrNull { it >= 0 } ?: -1
        val lastMappedSessionIndex = sessionIndexToMappedIndex.indexOfLast { it == lastMappedIndex }
        val isToolResult = if (lastMappedSessionIndex >= 0) {
            sessionMessages.getOrNull(lastMappedSessionIndex)?.metadataJson?.isToolCallMetadata() == true
        } else {
            false
        }
        return OpenAiCompatibleVolatilePlacement.tailMappedInsertIndex(
            mappedBodySize = (lastMappedIndex + 1).coerceAtLeast(0),
            isToolResult = isToolResult,
        )
    }

    private fun String.isToolCallMetadata(): Boolean =
        toMetadataJsonObject()?.get("call_id")?.jsonPrimitive?.contentOrNull != null
}

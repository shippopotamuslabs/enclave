package com.browntowndev.enclave.core.infrastructure.inference.appendonly

import com.browntowndev.enclave.core.infrastructure.inference.EngineInternalMessageMapper
import com.browntowndev.enclave.core.infrastructure.inference.wire.toMetadataJsonObject
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.appendonly.AppendOnlyMessage
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Normalized messages for append-only sync; excludes engine-internal rows not in committed transcripts. */
internal fun List<AgentLoopMessage>.toAppendOnlySyncMessages(): List<AppendOnlyMessage> =
    filterNot(EngineInternalMessageMapper::isExcludedFromCommittedProviderTranscript)
        .toProviderNormalizedMessages()

internal fun List<AgentLoopMessage>.toProviderNormalizedMessages(): List<AppendOnlyMessage> =
    map { message ->
        val metadata = message.metadataJson.toMetadataJsonObject()
        AppendOnlyMessage(
            role = message.role.name.lowercase(),
            content = message.content,
            toolCalls = metadata?.get("raw_tool_calls")?.toString(),
            toolCallId = metadata?.get("call_id")?.jsonPrimitive?.contentOrNull,
            name = null,
            id = message.id,
        )
    }

internal fun List<ToolDefinition>.toToolsFingerprint(): String {
    if (isEmpty()) return "tools:empty"
    return "tools:" + map { it.name }.sorted().joinToString(",")
}

package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam
import com.openai.models.chat.completions.ChatCompletionToolMessageParam
import com.openai.models.chat.completions.ChatCompletionUserMessageParam

internal fun shapeChangeReasons(
    previous: PromptCachePrefixDiagnostics.PrefixShape,
    current: PromptCachePrefixDiagnostics.PrefixShape,
): List<String> =
    listOfNotNull(
        if (previous.systemHash != current.systemHash) "system" else null,
        if (previous.toolsHash != current.toolsHash) "tools" else null,
        if (previous.wireHash != current.wireHash) "wire" else null,
        if (previous.frozenSidecarCount != current.frozenSidecarCount) "frozen_sidecar_count" else null,
        if (previous.liveSidecarPresent != current.liveSidecarPresent) "live_sidecar" else null,
    )

internal fun computeInputTokenDelta(
    previousInputTokens: Int?,
    currentInputTokens: Int?,
): Int? =
    if (previousInputTokens != null && currentInputTokens != null) {
        currentInputTokens - previousInputTokens
    } else {
        null
    }

internal fun ChatCompletionSystemMessageParam.Content.wireContentText(): String =
    when {
        isText() -> asText()
        isArrayOfContentParts() -> asArrayOfContentParts().joinToString("|") { it.textOrThrow() }
        else -> "content_parts"
    }

internal fun ChatCompletionUserMessageParam.Content.wireContentText(): String =
    when {
        isText() -> asText()
        isArrayOfContentParts() ->
            asArrayOfContentParts().joinToString("|") { part ->
                if (part.isText()) part.asText().textOrThrow() else "content_part"
            }
        else -> "content_parts"
    }

internal fun ChatCompletionAssistantMessageParam.Content.wireContentText(): String =
    when {
        isText() -> asText()
        isArrayOfContentParts() -> "content_parts"
        else -> "content_parts"
    }

internal fun ChatCompletionToolMessageParam.Content.wireContentText(): String =
    when {
        isText() -> asText()
        isArrayOfContentParts() -> asArrayOfContentParts().joinToString("|") { it.textOrThrow() }
        else -> "content_parts"
    }

package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.util.MediaResultParser
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import com.browntowndev.enclave.domain.util.malformedReasonOrNull
import com.browntowndev.enclave.domain.util.parsedOrNull
import kotlinx.coroutines.CancellationException

private const val TAG = "RustLoopInferenceService"

private val MEDIA_SIDE_EFFECT_TOOL_NAMES =
    setOf(
        ToolDefinition.GENERATE_IMAGE.name,
        ToolDefinition.GENERATE_VIDEO.name,
        ToolDefinition.GENERATE_MUSIC.name,
    )

internal class RustLoopToolSideEffects(
    private val modelType: ModelType,
) {
suspend fun emitToolSideEffects(
    toolName: String,
    resultJson: String,
    options: GenerationOptions,
    emit: suspend (InferenceEvent) -> Unit,
) {
    emitWebSearchSideEffect(
        toolName = toolName,
        resultJson = resultJson,
        options = options,
        emit = emit,
    )
    emitMediaSideEffect(
        toolName = toolName,
        resultJson = resultJson,
        emit = emit,
    )
}

internal suspend fun emitWebSearchSideEffect(
    toolName: String,
    resultJson: String,
    options: GenerationOptions,
    emit: suspend (InferenceEvent) -> Unit,
) {
    val isSearchTool =
        toolName == ToolDefinition.WEB_SEARCH.name || toolName == ToolDefinition.X_SEARCH.name
    if (!isSearchTool) return
    val assistantMessageId = options.assistantMessageId ?: return
    val webSearchOutcome = WebSearchResultParser.parse(assistantMessageId, resultJson)
    webSearchOutcome.parsedOrNull()?.let { sources ->
        if (sources.isNotEmpty()) {
            emit(InferenceEvent.WebSearchResults(sources, modelType))
        }
    }
    webSearchOutcome.malformedReasonOrNull()?.let { reason ->
        DebugLog.w(TAG, "web search result malformed reason=$reason")
    }
}

internal suspend fun emitMediaSideEffect(
    toolName: String,
    resultJson: String,
    emit: suspend (InferenceEvent) -> Unit,
) {
    if (toolName !in MEDIA_SIDE_EFFECT_TOOL_NAMES) return
    val mediaOutcome = MediaResultParser.parse(resultJson)
    mediaOutcome.parsedOrNull()?.let { mediaResult ->
        if (mediaResult.uris.isNotEmpty()) {
            emit(
                InferenceEvent.Media(
                    mediaUris = mediaResult.uris,
                    mediaIds = mediaResult.ids,
                    mediaTypes = mediaResult.types,
                    prompts = mediaResult.prompts,
                    modelType = modelType,
                ),
            )
        }
    }
    mediaOutcome.malformedReasonOrNull()?.let { reason ->
        DebugLog.w(TAG, "media result malformed reason=$reason")
    }
}
}

package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.util.AppendBlocksToolResultParser
import com.browntowndev.enclave.domain.util.MediaResultParser
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import com.browntowndev.enclave.domain.util.malformedReasonOrNull
import com.browntowndev.enclave.domain.util.parsedOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val TAG = "RustLoopInferenceService"

private val MEDIA_SIDE_EFFECT_TOOL_NAMES =
    setOf(
        ToolDefinition.GENERATE_IMAGE.name,
        ToolDefinition.GENERATE_VIDEO.name,
        ToolDefinition.GENERATE_MUSIC.name,
    )

internal class RustLoopToolSideEffects(
    private val modelType: ModelType,
    private val loggingPort: LoggingPort,
) {
suspend fun emitToolSideEffects(
    toolName: String,
    argumentsJson: String,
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
    emitAppendBlocksSideEffect(
        toolName = toolName,
        argumentsJson = argumentsJson,
        resultJson = resultJson,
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
        loggingPort.warning(TAG, "web search result malformed reason=$reason")
    }
}

internal suspend fun emitAppendBlocksSideEffect(
    toolName: String,
    argumentsJson: String,
    resultJson: String,
    emit: suspend (InferenceEvent) -> Unit,
) {
    if (toolName != ToolDefinition.APPEND_BLOCKS.name) return
    val appendBlocksOutcome = AppendBlocksToolResultParser.parseCompleteArtifact(resultJson)
    appendBlocksOutcome.parsedOrNull()?.let { artifact ->
        val artifactId = extractAppendBlocksArtifactId(argumentsJson)
        if (artifactId != null) {
            emit(
                InferenceEvent.Artifacts(
                    artifacts =
                        listOf(
                            ArtifactGenerationRequest(
                                artifactId = artifactId,
                                title = artifact.title,
                                content = artifact.documentJson,
                            ),
                        ),
                    modelType = modelType,
                ),
            )
        }
    }
    appendBlocksOutcome.malformedReasonOrNull()?.let { reason ->
        loggingPort.warning(TAG, "append_blocks result malformed reason=$reason")
    }
}

internal fun extractAppendBlocksArtifactId(argumentsJson: String): String? =
    try {
        val args = Json.parseToJsonElement(argumentsJson).jsonObject
        args["artifactId"]?.jsonPrimitive?.content
            ?: args["artifact_id"]?.jsonPrimitive?.content
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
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
        loggingPort.warning(TAG, "media result malformed reason=$reason")
    }
}
}

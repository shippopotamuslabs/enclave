package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import com.browntowndev.enclave.domain.util.malformedReasonOrNull
import com.browntowndev.enclave.domain.util.parsedOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

private const val TAG = "LiteRtInferenceService"

internal class LiteRtToolEventForwarder(
    private val toolExecutionEventPort: ToolExecutionEventPort,
    private val loggingPort: LoggingPort,
) {
    internal fun forwardToolExecutionEvents(
        scope: ProducerScope<InferenceEvent>,
        options: GenerationOptions,
        targetModelType: ModelType,
    ): Job =
        scope.launch {
            toolExecutionEventPort.events
                .filterIsInstance<ToolExecutionEvent.Finished>()
                .collect { event ->
                    handleFinishedToolEvent(
                        scope = scope,
                        event = event,
                        options = options,
                        targetModelType = targetModelType,
                    )
                }
        }

    internal suspend fun handleFinishedToolEvent(
        scope: ProducerScope<InferenceEvent>,
        event: ToolExecutionEvent.Finished,
        options: GenerationOptions,
        targetModelType: ModelType,
    ) {
        if (options.chatId != null && event.chatId != options.chatId) return
        if (options.userMessageId != null && event.userMessageId != options.userMessageId) return
        val resultJson = event.resultJson
        if (resultJson.isNullOrEmpty()) return
        val assistantMessageId = options.assistantMessageId ?: return
        emitWebSearchToolEvent(
            scope = scope,
            assistantMessageId = assistantMessageId,
            resultJson = resultJson,
            targetModelType = targetModelType,
        )
        emitMediaToolEvent(
            scope = scope,
            resultJson = resultJson,
            targetModelType = targetModelType,
        )
    }

    internal suspend fun emitWebSearchToolEvent(
        scope: ProducerScope<InferenceEvent>,
        assistantMessageId: MessageId,
        resultJson: String,
        targetModelType: ModelType,
    ) {
        val webSearchOutcome = WebSearchResultParser.parse(assistantMessageId, resultJson)
        webSearchOutcome.parsedOrNull()?.let { sources ->
            val validSources =
                sources.filter { it.url.isNotEmpty() && it.title.isNotEmpty() }
            if (validSources.isNotEmpty()) {
                scope.send(InferenceEvent.WebSearchResults(validSources, targetModelType))
            }
        }
        webSearchOutcome.malformedReasonOrNull()?.let { reason ->
            loggingPort.warning(
                TAG,
                "web search result malformed reason=$reason",
            )
        }
    }

    internal suspend fun emitMediaToolEvent(
        scope: ProducerScope<InferenceEvent>,
        resultJson: String,
        targetModelType: ModelType,
    ) {
        val mediaOutcome =
            com.browntowndev.enclave.domain.util.MediaResultParser.parse(resultJson)
        mediaOutcome.parsedOrNull()?.let { mediaResult ->
            if (mediaResult.uris.isNotEmpty()) {
                scope.send(
                    InferenceEvent.Media(
                        mediaUris = mediaResult.uris,
                        mediaIds = mediaResult.ids,
                        mediaTypes = mediaResult.types,
                        prompts = mediaResult.prompts,
                        modelType = targetModelType,
                    ),
                )
            }
        }
        mediaOutcome.malformedReasonOrNull()?.let { reason ->
            loggingPort.warning(
                TAG,
                "media result malformed reason=$reason",
            )
        }
    }
}

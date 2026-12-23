package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.util.ParseOutcome
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import com.browntowndev.enclave.domain.util.suspendRunCatching

internal fun preRetrievalToolRequest(context: TurnContext, toolName: String, argumentsJson: String): ToolCallRequest =
    ToolCallRequest(
        toolName = toolName,
        argumentsJson = argumentsJson,
        provider = context.config?.apiProvider?.name ?: "local",
        modelType = context.modelType,
        chatId = context.chatId,
        userMessageId = context.userMessageId,
        assistantMessageId = context.assistantMessageId,
    )

internal fun webSearchOutcomePair(
    messageId: MessageId,
    resultJson: String,
): Pair<List<WebSearchSource>, String?> =
    when (val outcome = WebSearchResultParser.parse(messageId, resultJson)) {
        is ParseOutcome.Parsed -> outcome.value to resultJson
        ParseOutcome.NotThisFormat ->
            emptyList<WebSearchSource>() to resultJson
        is ParseOutcome.Malformed ->
            // Degraded: malformed pre-retrieval payload yields no sources this turn.
            emptyList<WebSearchSource>() to null
    }

internal fun Result<Pair<List<WebSearchSource>, String?>>.orDegradedPreRetrieval(): Pair<List<WebSearchSource>, String?> =
    getOrElse { error ->
        if (error is Error) throw error
        // Degraded: pre-retrieval source unavailable this turn.
        emptyList<WebSearchSource>() to null
    }

/**
 * Encodes [params] and executes one pre-retrieval tool call, degrading
 * to empty sources on failure. Encoding stays inside the degraded
 * zone, matching the inline sequences this helper replaces.
 */
internal suspend fun executePreRetrieval(
    context: TurnContext,
    toolName: String,
    toolArgumentsCodecPort: ToolArgumentsCodecPort,
    toolExecutor: ToolExecutorPort,
    params: ToolParameters,
): Pair<List<WebSearchSource>, String?> =
    suspendRunCatching {
        val argumentsJson = toolArgumentsCodecPort.encode(params)
        val searchResult =
            toolExecutor.execute(
                request =
                    preRetrievalToolRequest(
                        context = context,
                        toolName = toolName,
                        argumentsJson = argumentsJson,
                    ),
            )
        webSearchOutcomePair(messageId = context.assistantMessageId, resultJson = searchResult.resultJson)
    }.orDegradedPreRetrieval()

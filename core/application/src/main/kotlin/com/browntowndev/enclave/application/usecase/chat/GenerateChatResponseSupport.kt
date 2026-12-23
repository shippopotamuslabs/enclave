package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.TelemetryClientBuild
import com.browntowndev.enclave.domain.model.telemetry.TelemetryCostSource
import com.browntowndev.enclave.domain.model.telemetry.TelemetryCostStatus
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderKey
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySourceKind
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetryId
import com.browntowndev.enclave.domain.util.suspendRunCatching

/** Marks the accumulator's web sources extracted for every URL extracted so far. */
internal fun syncExtractedUrls(
    accumulatorManager: ChatGenerationAccumulatorManager,
    urls: Set<String>,
) {
    if (urls.isNotEmpty()) {
        accumulatorManager.markWebSearchSourcesExtracted(urls.toList())
    }
}

/** Runs [block], degrading ordinary failures; Error (and cancellation) propagate unchanged. */
internal suspend fun reconcileDegraded(block: suspend () -> Unit) {
    val error = suspendRunCatching(block).exceptionOrNull() ?: return
    if (error is Error) throw error
}

internal fun responseModeToMode(responseMode: ChatResponseMode): Mode =
    when (responseMode) {
        ChatResponseMode.Fast -> Mode.FAST
        ChatResponseMode.Thinking -> Mode.THINKING
        ChatResponseMode.Council -> Mode.COUNCIL
        is ChatResponseMode.Other -> Mode.OTHER
    }

internal fun overrideTelemetryState(
    config: ActiveModelConfiguration,
    assistantMessageId: MessageId,
    chatId: ChatId,
): MessageGenerationState.TelemetryCaptured =
    MessageGenerationState.TelemetryCaptured(
        telemetry =
            TurnTelemetry(
                id = TurnTelemetryId("override-${config.id.value}"),
                messageId = assistantMessageId,
                chatId = chatId,
                sequenceIndex = 0,
                providerKey = TelemetryProviderKey.OTHER,
                providerLabel = config.name,
                modelId = config.modelId,
                modelLabel = config.name,
                sourceKind =
                    if (config.isLocal) {
                        TelemetrySourceKind.LOCAL
                    } else {
                        TelemetrySourceKind.REMOTE
                    },
                requestStartedAtMs = 0L,
                firstOutputTokenAtMs = null,
                completedAtMs = null,
                inputTokens = null,
                outputTokens = null,
                reasoningTokens = null,
                cachedInputTokens = null,
                cacheReadInputTokens = null,
                cacheWriteInputTokens = null,
                cacheCreationInputTokens = null,
                costUsd = null,
                costStatus = TelemetryCostStatus.UNAVAILABLE,
                costSource = TelemetryCostSource.NOT_AVAILABLE,
                clientBuild = TelemetryClientBuild("", 0L, 1),
            ),
        modelType = ModelType.FAST,
    )

internal fun shouldSkipFinalPersistenceForBackgroundCancellation(
    mode: Mode,
    backgroundInferenceEnabled: Boolean,
    terminalSeen: Boolean,
): Boolean = mode == Mode.COUNCIL || (backgroundInferenceEnabled && !terminalSeen)

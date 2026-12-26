package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase.SegmentKind
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.TokenCounts
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.estimateTokenCount
import com.browntowndev.enclave.domain.model.inference.GenerationEvent
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch

/** Optional telemetry plumbing for one buffered Llama turn (ENC-936 grouping). */
internal data class LlamaTelemetryContext(
    val timing: InferenceTurnTiming?,
    val captureContext: InferenceTelemetrySupport.CaptureContext?,
    val telemetrySupport: InferenceTelemetrySupport?,
)

internal data class BufferedGeneration(
    val fullText: String,
    val accumulatedThought: String = "",
    val promptTokens: Int? = null,
    val generatedTokens: Int? = null,
    val prefixReusedTokens: Int? = null,
)

internal class BufferedStreamState {
    var completedText: String? = null
    var promptTokens: Int? = null
    var generatedTokens: Int? = null
    var prefixReusedTokens: Int? = null
    val accumulatedThought = StringBuilder()
    var isThinking = false
    var buffer = ""
    var sawToken = false
}

/**
 * Collects one buffered llama.cpp turn. Owns the [BufferedStreamState] for the
 * turn and emits thinking/visible segments through [emitEvent] as token events
 * arrive. Constructed once per turn by the service; callers pass only the next
 * generation event.
 */
internal class BufferedGenerationCollector(
    private val emitVisible: Boolean,
    private val timing: InferenceTurnTiming?,
    private val targetModelType: ModelType,
    private val processThinkingTokens: ProcessThinkingTokensUseCase,
    private val emitEvent: suspend (InferenceEvent) -> Unit,
) {
    private val state = BufferedStreamState()

    suspend fun handleToken(event: GenerationEvent.Token) {
        state.sawToken = true
        val processState =
            processThinkingTokens(
                currentBuffer = state.buffer,
                newChunk = event.text,
                isThinking = state.isThinking,
            )
        state.buffer = processState.buffer
        state.isThinking = processState.isThinking
        processState.emittedSegments.forEach { segment ->
            emitSegment(segment = segment)
        }
    }

    suspend fun handleCompleted(event: GenerationEvent.Completed) {
        state.promptTokens = event.promptTokens
        state.generatedTokens = event.generatedTokens
        state.prefixReusedTokens = event.prefixReusedTokens
        if (state.sawToken) {
            flushRemainder()
        } else if (event.fullText.isNotBlank()) {
            emitProcessedText(
                rawText = event.fullText,
                emitEvent = { streamedEvent ->
                    forwardFallbackEvent(event = streamedEvent)
                },
            )
        }
        state.completedText = event.fullText
    }

    fun toBufferedGeneration(): BufferedGeneration =
        BufferedGeneration(
            fullText = state.completedText.orEmpty(),
            accumulatedThought = state.accumulatedThought.toString(),
            promptTokens = state.promptTokens,
            generatedTokens = state.generatedTokens,
            prefixReusedTokens = state.prefixReusedTokens,
        )

    private suspend fun emitSegment(segment: ProcessThinkingTokensUseCase.EmittedSegment) {
        when (segment.kind) {
            SegmentKind.THINKING -> {
                timing?.markFirstOutput()
                state.accumulatedThought.append(segment.text)
                emitEvent(InferenceEvent.Thinking(segment.text, targetModelType))
            }
            SegmentKind.VISIBLE -> {
                timing?.markFirstOutput()
                if (emitVisible) {
                    emitEvent(InferenceEvent.PartialResponse(segment.text, targetModelType))
                }
            }
        }
    }

    private suspend fun flushRemainder() {
        if (state.buffer.isEmpty()) return
        if (state.isThinking) {
            timing?.markFirstOutput()
            state.accumulatedThought.append(state.buffer)
            emitEvent(InferenceEvent.Thinking(state.buffer, targetModelType))
        } else {
            timing?.markFirstOutput()
            if (emitVisible) {
                emitEvent(InferenceEvent.PartialResponse(state.buffer, targetModelType))
            }
        }
    }

    private suspend fun emitProcessedText(
        rawText: String,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        var isThinking = false
        var buffer = ""
        val processState =
            processThinkingTokens(
                currentBuffer = buffer,
                newChunk = rawText,
                isThinking = isThinking,
            )
        buffer = processState.buffer
        isThinking = processState.isThinking

        processState.emittedSegments.forEach { segment ->
            when (segment.kind) {
                SegmentKind.THINKING -> {
                    timing?.markFirstOutput()
                    emitEvent(InferenceEvent.Thinking(segment.text, targetModelType))
                }
                SegmentKind.VISIBLE -> {
                    timing?.markFirstOutput()
                    emitEvent(InferenceEvent.PartialResponse(segment.text, targetModelType))
                }
            }
        }

        if (buffer.isNotEmpty()) {
            if (isThinking) {
                timing?.markFirstOutput()
                emitEvent(InferenceEvent.Thinking(buffer, targetModelType))
            } else {
                timing?.markFirstOutput()
                emitEvent(InferenceEvent.PartialResponse(buffer, targetModelType))
            }
        }
    }

    private suspend fun forwardFallbackEvent(event: InferenceEvent) {
        when (event) {
            is InferenceEvent.Thinking -> emitEvent(event)
            is InferenceEvent.PartialResponse -> if (emitVisible) emitEvent(event)
            else -> Unit
        }
    }
}

internal suspend fun streamBufferedGeneration(
    events: Flow<GenerationEvent>,
    collector: BufferedGenerationCollector,
    onAfterToken: suspend () -> Unit,
): BufferedGeneration {
    events.catch { throw it }.collect { event ->
        when (event) {
            is GenerationEvent.Token -> {
                collector.handleToken(event)
                onAfterToken()
            }
            is GenerationEvent.Completed -> collector.handleCompleted(event)
            is GenerationEvent.Error -> {
                throw event.throwable
            }
        }
    }
    return collector.toBufferedGeneration()
}

internal suspend fun forwardBufferedLlamaEvent(
    event: InferenceEvent,
    onTextToken: suspend (String) -> Unit,
    onThinkingToken: suspend (String) -> Unit,
) {
    when (event) {
        is InferenceEvent.Thinking -> onThinkingToken(event.chunk)
        is InferenceEvent.PartialResponse -> onTextToken(event.chunk)
        else -> Unit
    }
}

internal fun buildLlamaTurnTelemetry(
    buffered: BufferedGeneration,
    rawText: String,
    turnOptions: GenerationOptions,
    telemetryContext: LlamaTelemetryContext,
): TurnTelemetry? {
    val timing = telemetryContext.timing
    val captureContext = telemetryContext.captureContext
    val telemetrySupport = telemetryContext.telemetrySupport
    val outputTokens =
        buffered.generatedTokens
            ?: estimateTokenCount(rawText)
    val reasoningTokens = estimateTokenCount(buffered.accumulatedThought)
    val inputTokens =
        listOfNotNull(buffered.prefixReusedTokens, buffered.promptTokens)
            .takeIf { it.isNotEmpty() }
            ?.sum()
    if (telemetrySupport == null || timing == null || captureContext == null) {
        return null
    }
    return telemetrySupport.localTurnTelemetry(
        context = captureContext,
        providerLabel = "llama.cpp",
        modelLabel = turnOptions.modelId ?: "local",
        timing = timing,
        tokens =
            TokenCounts(
                outputTokens = outputTokens,
                inputTokens = inputTokens,
                cacheReadInputTokens = buffered.prefixReusedTokens,
                reasoningTokens = reasoningTokens,
            ),
    )
}

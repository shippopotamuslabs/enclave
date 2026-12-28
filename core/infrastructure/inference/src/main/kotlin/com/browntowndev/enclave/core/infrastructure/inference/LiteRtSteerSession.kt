package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ProducerScope

internal const val LITERT_STEER_PREFILL_OPERATION: String = "litert.steer.prefill"
/** Accepted LiteRT cost. Success detail only; the steer text never goes here. */
internal const val LITERT_STEER_FULL_PREFILL: String = "full re-prefill"

internal class LiteRtSteerRecreateException(cause: Throwable) :
    Exception(cause.message ?: "litert conversation recreate failed", cause)

private class LiteRtSteerInterrupt : RuntimeException()

private data class SteeredSend(val envelope: String, val conversation: OnDeviceConversationPort)

internal data class LiteRtOpenTurn(
    val scope: ProducerScope<InferenceEvent>,
    val options: GenerationOptions,
    val targetModelType: ModelType,
    val state: LiteRtTurnState,
    val captureContext: InferenceTelemetrySupport.CaptureContext?,
    val timing: InferenceTurnTiming?,
)

/** Cancels a LiteRT exchange for a pending steer and continues the same turn. The envelope is the follow-up send. */
internal class LiteRtSteerSession(
    private val feed: CloudTurnSteerFeed?,
    private val emitOperationOutcome: EmitOperationOutcomeUseCase?,
    private val conversationManager: ConversationManagerPort,
    private val loggingPort: LoggingPort,
) {
    private var committed: List<ChatMessage>? = null
    private var textMark: Int = 0
    private var stripImages = false

    suspend fun run(runner: LiteRtTurnRunner, prompt: String, turn: LiteRtOpenTurn) {
        var nextPrompt = prompt
        var conversation = conversationManager.getConversation(turn.targetModelType, turn.options) {
            turn.scope.send(InferenceEvent.EngineLoading(turn.targetModelType))
        }
        turn.scope.send(InferenceEvent.Processing(turn.targetModelType))
        if (BuildConfig.DEBUG) {
            loggingPort.debug(TAG, "Sending prompt promptChars=${prompt.length} modelType=${turn.targetModelType}")
        }
        var steering = true
        while (steering) {
            val resumed = if (!collectUntilSteer(runner, conversation, nextPrompt, turn)) null else resume(turn, prompt)
            nextPrompt = resumed?.envelope ?: nextPrompt
            conversation = resumed?.conversation ?: conversation
            steering = resumed != null
        }
        runner.emitLiteRtTurnTelemetry(
            scope = turn.scope, conversation = conversation, state = turn.state, prompt = prompt,
            options = turn.options, timing = turn.timing, captureContext = turn.captureContext,
            targetModelType = turn.targetModelType,
        )
        turn.scope.send(InferenceEvent.Finished(turn.targetModelType))
    }

    private suspend fun collectUntilSteer(
        runner: LiteRtTurnRunner,
        conversation: OnDeviceConversationPort,
        prompt: String,
        turn: LiteRtOpenTurn,
    ): Boolean {
        var steerStop = false
        val options = if (!stripImages) turn.options else turn.options.copy(imageUris = emptyList())
        return try {
            conversation.sendMessageAsync(prompt, options).collect { response ->
                runner.handleConversationResponse(
                    scope = turn.scope, response = response, state = turn.state,
                    timing = turn.timing, targetModelType = turn.targetModelType,
                )
                if (pending(turn.options) == null) return@collect
                steerStop = true
                conversation.cancelProcess()
                throw LiteRtSteerInterrupt()
            }
            flushed(runner, turn, resume = false)
        } catch (_: LiteRtSteerInterrupt) {
            flushed(runner, turn, resume = true)
        } catch (cancelled: CancellationException) {
            if (!steerStop) throw cancelled
            flushed(runner, turn, resume = true)
        }
    }

    private suspend fun flushed(runner: LiteRtTurnRunner, turn: LiteRtOpenTurn, resume: Boolean): Boolean {
        runner.flushRemainingBuffer(turn.scope, turn.state, turn.targetModelType)
        if (resume) turn.state.isThinking = false
        return resume
    }

    private suspend fun resume(turn: LiteRtOpenTurn, originalPrompt: String): SteeredSend? {
        val pending = pending(turn.options) ?: return null
        turn.scope.send(InferenceEvent.AnswerStreamBoundary(turn.targetModelType))
        val partial = slicePartial(turn.state)
        val base = committed ?: (conversationManager.telemetryContext().history + ChatMessage(role = Role.USER, content = originalPrompt))
        val preface = if (partial.isEmpty()) base else base + ChatMessage(role = Role.ASSISTANT, content = partial)
        val recreated = try {
            conversationManager.setHistory(preface)
            conversationManager.closeConversation()
            conversationManager.getConversation(turn.targetModelType, turn.options) {
                turn.scope.send(InferenceEvent.EngineLoading(turn.targetModelType))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw LiteRtSteerRecreateException(failure)
        }
        if (!consume(turn.options, pending.id)) return null
        val envelope = SteeringEnvelope.modelFacing(pending.verbatim)
        stripImages = true
        committed = preface + ChatMessage(role = Role.USER, content = envelope)
        textMark = turn.state.accumulatedText.length
        emitFullPrefill()
        return SteeredSend(envelope = envelope, conversation = recreated)
    }

    private suspend fun pending(options: GenerationOptions): CloudSteerSubmit? {
        val steerFeed = feed ?: return null
        val chatId = options.chatId ?: return null
        val assistantMessageId = options.assistantMessageId ?: return null
        return steerFeed.peek(ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantMessageId))
    }

    private suspend fun consume(options: GenerationOptions, steerId: String): Boolean {
        val steerFeed = feed ?: return false
        val chatId = options.chatId ?: return false
        val assistantMessageId = options.assistantMessageId ?: return false
        return steerFeed.consumeFolded(
            key = ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantMessageId),
            steerId = steerId,
        )
    }

    private fun slicePartial(state: LiteRtTurnState): String {
        val text = state.accumulatedText.toString()
        return if (textMark <= text.length) text.substring(textMark) else text
    }

    private suspend fun emitFullPrefill() {
        emitOperationOutcome?.invoke(
            OperationOutcome(
                eventId = UUID.randomUUID().toString(),
                timestampMs = System.currentTimeMillis(),
                operationName = LITERT_STEER_PREFILL_OPERATION,
                outcome = OperationOutcomeKind.SUCCESS,
                errorMessage = LITERT_STEER_FULL_PREFILL,
                isTerminal = false,
            ),
        )
    }

    private companion object {
        private const val TAG = "LiteRtInferenceService"
    }
}

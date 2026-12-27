package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurnsProvider
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationHistoryHandler
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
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

internal data class SteeredSend(val envelope: String, val conversation: OnDeviceConversationPort)

internal data class LiteRtOpenTurn(
    val scope: ProducerScope<InferenceEvent>,
    val options: GenerationOptions,
    val targetModelType: ModelType,
    val state: LiteRtTurnState,
    val captureContext: InferenceTelemetrySupport.CaptureContext?,
    val timing: InferenceTurnTiming?,
)

/** Peek, cancel, and resume support for a pending LiteRT steer. The turn loop lives in [LiteRtTurnRunner]. */
internal class LiteRtSteerSession(
    private val feed: CloudTurnSteerFeed?,
    private val emitOperationOutcome: EmitOperationOutcomeUseCase?,
    private val conversationManager: ConversationManagerPort,
    private val nativeToolTurnsProvider: CompletedNativeToolTurnsProvider,
) {
    private var committed: List<ChatMessage>? = null
    private var textMark: Int = 0
    private var thoughtMark: Int = 0
    private var toolMark: Int = 0

    suspend fun peek(options: GenerationOptions): CloudSteerSubmit? {
        val steerFeed = feed ?: return null
        val chatId = options.chatId ?: return null
        val assistantMessageId = options.assistantMessageId ?: return null
        return steerFeed.peek(ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantMessageId))
    }

    suspend fun cancel(conversation: OnDeviceConversationPort, options: GenerationOptions): Boolean {
        if (peek(options) == null) return false
        conversation.cancelProcess()
        return true
    }

    suspend fun resume(turn: LiteRtOpenTurn, originalPrompt: String): SteeredSend? {
        val pending = peek(turn.options) ?: return null
        turn.scope.send(InferenceEvent.AnswerStreamBoundary(turn.targetModelType))
        val partial = slicePartial(turn.state)
        // ENC-1245: the amended original turn carries the turn's image URIs so the recreated
        // preface still shows the photo; the envelope send itself stays image-free (ENC-1209).
        // Text-only turns encode "null" metadata, byte-identical to plain text rows.
        val base = committed ?: (
            conversationManager.telemetryContext().history +
                ChatMessage(
                    role = Role.USER, content = originalPrompt,
                    metadataJson = ConversationHistoryHandler.imageUrisMetadataJson(turn.options.imageUris),
                )
            )
        // ENC-1242: completed native tool turns live only in the live conversation,
        // which close drops; carry this slice's turns on the closing assistant row.
        val recordedTurns = nativeToolTurnsProvider.completedNativeToolTurns()
        val sliceTurns = if (toolMark <= recordedTurns.size) recordedTurns.drop(toolMark) else recordedTurns
        // Always close the slice with an assistant row before the envelope, even when no
        // visible text landed (ENC-1241); a thought-only slice keeps its thought text there.
        val preface =
            base +
                ChatMessage(
                    role = Role.ASSISTANT,
                    content = partial.ifEmpty { sliceThought(turn.state) },
                    metadataJson =
                        if (sliceTurns.isEmpty()) {
                            "null"
                        } else {
                            ConversationHistoryHandler.nativeToolTurnsMetadataJson(sliceTurns)
                        },
                )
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
        committed = preface + ChatMessage(role = Role.USER, content = envelope)
        textMark = turn.state.accumulatedText.length
        thoughtMark = turn.state.accumulatedThought.length
        toolMark = recordedTurns.size
        emitFullPrefill()
        return SteeredSend(envelope = envelope, conversation = recreated)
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

    private fun slicePartial(state: LiteRtTurnState): String = sliceSince(state.accumulatedText, textMark)

    private fun sliceThought(state: LiteRtTurnState): String = sliceSince(state.accumulatedThought, thoughtMark)

    private fun sliceSince(builder: StringBuilder, mark: Int): String {
        val text = builder.toString()
        return if (mark <= text.length) text.substring(mark) else text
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
}

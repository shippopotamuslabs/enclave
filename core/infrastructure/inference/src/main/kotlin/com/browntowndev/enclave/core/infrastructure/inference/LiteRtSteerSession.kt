package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurn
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

/**
 * Resume outcome for the turn loop. A null [envelope] means adopt [conversation]
 * and stop without sending: the recreate already closed the old conversation, so
 * sending on it is unsafe (ENC-1247 consume miss). A non-null [envelope] means
 * send it on the adopted [conversation].
 */
internal data class SteeredSend(
    val envelope: String?,
    val conversation: OnDeviceConversationPort,
)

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

    suspend fun resume(turn: LiteRtOpenTurn, originalPrompt: String, epochAtHandoff: Int): SteeredSend? {
        val pending = peek(turn.options) ?: return null
        turn.scope.send(InferenceEvent.AnswerStreamBoundary(turn.targetModelType))
        val partial = sliceSince(turn.state.accumulatedText, textMark)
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
        // ENC-1242 retry seeding: a fresh session after an engine retry starts at
        // mark 0 against a recorder the failed attempt already fed. Turns already
        // committed in the base history must not slice again; turns the failed
        // attempt completed but never committed still slice exactly once here.
        if (committed == null) {
            toolMark =
                base.sumOf { ConversationHistoryHandler.nativeToolTurnsFromMetadataJson(it.metadataJson).size }
        }
        // ENC-1242: completed native tool turns live only in the live conversation,
        // which close drops; carry this slice's turns on the closing assistant row.
        // Always close the slice with an assistant row before the envelope, even when no
        // visible text landed (ENC-1241); a thought-only slice keeps its thought text there.
        val closingContent = partial.ifEmpty { sliceSince(turn.state.accumulatedThought, thoughtMark) }
        var settledTurns = nativeToolTurnsProvider.completedNativeToolTurns()
        var preface = base + closingRow(closingContent, sliceTurnsOf(settledTurns))
        // ENC-1243 review F1: abort before recreate if a user stop landed
        // after the handoff snapshot (e.g. during the boundary send above).
        abortResumeIfUserStopped(epochAtHandoff)
        var recreated: OnDeviceConversationPort
        while (true) {
            recreated =
                try {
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
            // ENC-1242: a tool can complete on an IO thread during close/recreate,
            // after the snapshot above. Fold late turns into the closing row and
            // rebuild until the record stops growing; the interrupted generation
            // is cancelled, so the record quiesces.
            val nowTurns = nativeToolTurnsProvider.completedNativeToolTurns()
            if (nowTurns.size <= settledTurns.size) break
            settledTurns = nowTurns
            preface = base + closingRow(closingContent, sliceTurnsOf(settledTurns))
        }
        // ENC-1243 review F1: prepareForGetConversation cleared the latch
        // during recreate, so a user stop landing anywhere in the recreate
        // suspends is visible here only through the epoch (or a latch set
        // after the prepare). Abort before consume: the steer stays pending
        // and no envelope is sent on the recreated conversation.
        abortResumeIfUserStopped(epochAtHandoff)
        val envelope = SteeringEnvelope.modelFacing(pending.verbatim)
        // ENC-1242/1247: setHistory above already committed the preface to the engine
        // cache, so committed and the marks advance exactly as on a consume hit,
        // minus the envelope row a miss never sends. A later resume then slices
        // from the committed preface instead of re-appending the partial.
        val consumed = consume(turn.options, pending.id)
        committed =
            if (consumed) preface + ChatMessage(role = Role.USER, content = envelope) else preface
        // ENC-1244: history has changed in this turn (both outcomes above
        // committed the preface). A later non-cancellation failure must not
        // take the one-shot retry, which resends the original prompt.
        turn.state.steerPrefaceCommitted = true
        textMark = turn.state.accumulatedText.length
        thoughtMark = turn.state.accumulatedThought.length
        toolMark = settledTurns.size
        if (!consumed) {
            return SteeredSend(envelope = null, conversation = recreated)
        }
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

    private fun sliceTurnsOf(recorded: List<CompletedNativeToolTurn>): List<CompletedNativeToolTurn> =
        recorded.drop(minOf(toolMark, recorded.size))

    private fun closingRow(content: String, turns: List<CompletedNativeToolTurn>): ChatMessage =
        ChatMessage(
            role = Role.ASSISTANT,
            content = content,
            metadataJson = ConversationHistoryHandler.nativeToolTurnsMetadataJson(turns),
        )

    private fun abortResumeIfUserStopped(epochAtHandoff: Int) {
        if (conversationManager.currentCancellationEpoch != epochAtHandoff ||
            conversationManager.isCurrentGenerationCancelled()
        ) {
            throw CancellationException("LiteRT steer resume aborted: user stop cancelled the generation")
        }
    }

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

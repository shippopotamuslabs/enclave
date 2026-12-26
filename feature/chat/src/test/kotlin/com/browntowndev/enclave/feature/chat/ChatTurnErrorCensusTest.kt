package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceErrorClassifier
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * End-to-end census across all 8 failure classes plus combined Fast-mode acceptance:
 * zero assistant messages added, zero error copy in message content/storage,
 * zero Final Review cards, and exact inline surface copy + recovery action.
 */
class ChatTurnErrorCensusTest {
    private val chatId = ChatId("chat-census")
    private val userId = MessageId("user-1")
    private val assistantId = MessageId("assistant-1")

    private fun userMessage(text: String = "Test prompt") =
        Message(
            id = userId,
            chatId = chatId,
            role = Role.USER,
            content = Content(text),
            messageState = MessageState.COMPLETE,
            createdAt = 1L,
        )

    private fun projectFailure(
        error: Throwable,
        partialContent: String = "",
    ): Pair<ChatMessageProjectionResult, ChatNotice> {
        val failure = ChatInferenceErrorClassifier.classify(error) { "CENS-2345" }
        val snapshot =
            AccumulatedMessages(
                messages =
                    mapOf(
                        assistantId to
                            MessageSnapshot(
                                messageId = assistantId,
                                modelType = ModelType.DEFAULT,
                                content = partialContent,
                                thinkingRaw = "",
                                messageState = MessageState.COMPLETE,
                                pipelineStep = null,
                                failureErrorCategory = failure.category,
                                failureKind = failure.kind,
                                failureCorrelationId = failure.correlationId,
                            ),
                    ),
            )
        val projector = ChatMessageProjector()
        val projected =
            projector.project(
                dbMessages = listOf(userMessage()),
                activeSnapshot = snapshot,
                activeKey = ActiveChatTurnKey(chatId, assistantId),
            )
        return projected to projector.drainNotices().single()
    }

    @Test
    fun `combined acceptance - missing BYOK credential adds no assistant msg or Final Review card`() {
        val (projected, notice) =
            projectFailure(
                InferenceModelNotConfiguredException("OpenRouter credentials must be stored in your BYOK vault"),
            )
        assertEquals(listOf(userId), projected.messages.map { it.id })
        assertTrue(projected.messages.none { it.content.pipelineStep != null })
        assertEquals("Can't access this provider's key", notice.title)
        assertEquals(ChatTurnErrorAction.OPEN_SETTINGS, notice.action)
        assertEquals(userId.value, notice.targetMessageId)
        assertFalse(notice.body.contains("check your API key and settings", ignoreCase = true))
    }

    @Test
    fun `combined acceptance - provider down adds no assistant msg and offers Pick another model`() {
        val (projected, notice) = projectFailure(ProvidedInferenceException.Upstream(502, "provided_upstream_error"))
        assertEquals(listOf(userId), projected.messages.map { it.id })
        assertEquals("This model is unavailable", notice.title)
        assertEquals(ChatTurnErrorAction.PICK_ANOTHER_MODEL, notice.action)
        assertFalse(notice.title.contains("502"))

        val (modelProjected, modelNotice) =
            projectFailure(ProvidedInferenceException.Upstream(404, "provided_model_not_found"))
        assertEquals(listOf(userId), modelProjected.messages.map { it.id })
        assertEquals("This model isn't available", modelNotice.title)
        assertEquals(ChatTurnErrorAction.PICK_ANOTHER_MODEL, modelNotice.action)
        assertFalse(modelNotice.title.contains("key", ignoreCase = true))
    }

    @Test
    fun `census covers network offline, entitlement, rate limit, allowance, agent loop, mid-stream, and unknown`() {
        val offline = projectFailure(InferenceIOException("offline"))
        assertEquals(listOf(userId), offline.first.messages.map { it.id })
        assertEquals(ChatTurnErrorAction.RETRY, offline.second.action)

        val entitlement = projectFailure(ProvidedInferenceException.EntitlementRequired("entitlement_required"))
        assertEquals(listOf(userId), entitlement.first.messages.map { it.id })
        assertEquals(ChatTurnErrorAction.UPGRADE, entitlement.second.action)

        val keyNotProvisioned = projectFailure(ProvidedInferenceException.KeyNotProvisioned())
        assertEquals(listOf(userId), keyNotProvisioned.first.messages.map { it.id })
        assertEquals(ChatTurnErrorAction.RETRY, keyNotProvisioned.second.action)
        assertFalse(keyNotProvisioned.second.title == entitlement.second.title)

        val rateLimit = projectFailure(ProvidedInferenceException.RateLimited())
        assertEquals(listOf(userId), rateLimit.first.messages.map { it.id })
        assertEquals(ChatTurnErrorAction.RETRY, rateLimit.second.action)

        val allowance = projectFailure(ProvidedInferenceException.AllowanceExhausted())
        assertEquals(listOf(userId), allowance.first.messages.map { it.id })
        assertEquals(ChatTurnErrorAction.UPGRADE, allowance.second.action)

        val agentLoop = projectFailure(AgentFailureException(ChatInferenceFailureKind.AGENT_LIMIT, "max_turns"))
        assertEquals(listOf(userId), agentLoop.first.messages.map { it.id })
        assertEquals(ChatTurnErrorAction.RETRY, agentLoop.second.action)

        val partial =
            projectFailure(
                ProvidedInferenceException.StreamEndedUnexpectedly(),
                partialContent = "Partial streamed answer",
            )
        assertEquals("Partial streamed answer", partial.first.messages.last().content.text)
        assertEquals(assistantId.value, partial.second.targetMessageId)
        assertTrue(partial.second.isPartialStream)
        assertEquals(ChatTurnErrorAction.RETRY, partial.second.action)

        val unknown = projectFailure(IllegalStateException("secret internal detail"))
        assertEquals(listOf(userId), unknown.first.messages.map { it.id })
        assertEquals("Something went wrong", unknown.second.title)
        assertEquals("CENS-2345", unknown.second.correlationId)
        assertFalse(unknown.second.body.contains("secret internal detail"))
        assertNull(unknown.first.messages.single().content.pipelineStep)
    }
}

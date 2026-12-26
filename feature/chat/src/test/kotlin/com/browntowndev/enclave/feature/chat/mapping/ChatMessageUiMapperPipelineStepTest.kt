package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ChatMessageUiMapperPipelineStepTest {
    private val mapper = ChatMessageUiMapper()
    private val displayNames =
        mapOf(
            ModelType.DEFAULT to ModelDisplayNameResult.Resolved("Default"),
            ModelType.FINAL_SYNTHESIS to ModelDisplayNameResult.Resolved("Final Review"),
        )

    private fun messageWithStep(
        modelType: ModelType?,
        pipelineStep: PipelineStep?,
    ) = Message(
        id = MessageId("msg-${modelType?.name ?: "null"}"),
        chatId = ChatId("chat-1"),
        role = Role.ASSISTANT,
        content = Content(text = "Answer", pipelineStep = pipelineStep),
        messageState = MessageState.COMPLETE,
        modelType = modelType,
    )

    @Test
    fun `legacy non-council FINAL row maps pipelineStep to null`() {
        assertNull(
            mapper.map(messageWithStep(ModelType.DEFAULT, PipelineStep.FINAL), displayNames).content.pipelineStep,
        )
        assertNull(
            mapper.map(messageWithStep(null, PipelineStep.FINAL), displayNames).content.pipelineStep,
        )
    }

    @Test
    fun `council FINAL_SYNTHESIS row preserves FINAL pipelineStep`() {
        assertEquals(
            PipelineStepUi.FINAL,
            mapper
                .map(messageWithStep(ModelType.FINAL_SYNTHESIS, PipelineStep.FINAL), displayNames)
                .content.pipelineStep,
        )
    }
}

package com.browntowndev.enclave.domain.model.chat

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatModelConfigurationPolicyTest {
    @Test
    fun `returns false when assignments list is empty`() {
        assertFalse(ChatModelConfigurationPolicy.hasConfiguredChatModel(emptyList()))
    }

    @Test
    fun `returns false when only non-chat slots are configured`() {
        val assignments =
            listOf(
                DefaultModelAssignment(modelType = ModelType.TTS, ttsProviderId = TtsProviderId("tts-1")),
                DefaultModelAssignment(modelType = ModelType.LIVE_VOICE, liveVoiceProviderId = LiveVoiceProviderId("lv-1")),
                DefaultModelAssignment(modelType = ModelType.IMAGE_GENERATION, mediaProviderId = MediaProviderId("img-1")),
                DefaultModelAssignment(modelType = ModelType.VISION, localConfigId = LocalModelConfigurationId("vis-1")),
            )

        assertFalse(ChatModelConfigurationPolicy.hasConfiguredChatModel(assignments))
    }

    @Test
    fun `returns false when chat slot assignment has no local or api config id`() {
        val assignments =
            listOf(
                DefaultModelAssignment(modelType = ModelType.DEFAULT),
                DefaultModelAssignment(modelType = ModelType.MAIN),
            )

        assertFalse(ChatModelConfigurationPolicy.hasConfiguredChatModel(assignments))
    }

    @Test
    fun `returns true when any chat slot has a local config id`() {
        val assignments =
            listOf(
                DefaultModelAssignment(
                    modelType = ModelType.DEFAULT,
                    localConfigId = LocalModelConfigurationId("local-chat-1"),
                ),
            )

        assertTrue(ChatModelConfigurationPolicy.hasConfiguredChatModel(assignments))
    }

    @Test
    fun `returns true when any chat slot has a byok api config id`() {
        val assignments =
            listOf(
                DefaultModelAssignment(
                    modelType = ModelType.MAIN,
                    apiConfigId = ApiModelConfigurationId("api-chat-1"),
                ),
            )

        assertTrue(ChatModelConfigurationPolicy.hasConfiguredChatModel(assignments))
    }

    @Test
    fun `returns true when any chat slot has a provided assignment`() {
        val assignments =
            listOf(
                DefaultModelAssignment(
                    modelType = ModelType.DEFAULT,
                    source = ModelSource.PROVIDED,
                    providedModelId = "openai/gpt-5",
                ),
            )

        assertTrue(ChatModelConfigurationPolicy.hasConfiguredChatModel(assignments))
    }
}

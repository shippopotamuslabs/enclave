package com.browntowndev.enclave.feature.chat.service

import android.content.Intent
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ChatInferenceServiceIntentCodecTest {
    @Test
    fun `round trips api override`() {
        val override =
            ChatModelOverride.Api(
                configId = ApiModelConfigurationId("api-claude"),
                displayName = "Claude Sonnet",
            )
        val intent = Intent()
        ChatInferenceServiceIntentCodec.putModelOverride(intent, override)

        assertEquals(override, ChatInferenceServiceIntentCodec.getModelOverride(intent))
    }

    @Test
    fun `round trips local override`() {
        val override =
            ChatModelOverride.Local(
                configId = LocalModelConfigurationId("local-qwen"),
                displayName = "Qwen Override",
            )
        val intent = Intent()
        ChatInferenceServiceIntentCodec.putModelOverride(intent, override)

        assertEquals(override, ChatInferenceServiceIntentCodec.getModelOverride(intent))
    }

    @Test
    fun `round trips provided override`() {
        val override =
            ChatModelOverride.Provided(
                configId = ProvidedModelConfigurationId("openai/gpt-5"),
                displayName = "OpenAI: GPT-5",
            )
        val intent = Intent()
        ChatInferenceServiceIntentCodec.putModelOverride(intent, override)

        assertEquals(override, ChatInferenceServiceIntentCodec.getModelOverride(intent))
    }

    @Test
    fun `legacy boolean-only local intent falls back to local override`() {
        val intent =
            Intent().apply {
                putExtra(ChatInferenceServiceIntentCodec.EXTRA_MODEL_OVERRIDE_CONFIG_ID, "local-qwen")
                putExtra(ChatInferenceServiceIntentCodec.EXTRA_MODEL_OVERRIDE_IS_LOCAL, true)
                putExtra(ChatInferenceServiceIntentCodec.EXTRA_MODEL_OVERRIDE_DISPLAY_NAME, "Qwen Override")
            }

        assertEquals(
            ChatModelOverride.Local(
                configId = LocalModelConfigurationId("local-qwen"),
                displayName = "Qwen Override",
            ),
            ChatInferenceServiceIntentCodec.getModelOverride(intent),
        )
    }

    @Test
    fun `legacy boolean-only api intent falls back to api override`() {
        val intent =
            Intent().apply {
                putExtra(ChatInferenceServiceIntentCodec.EXTRA_MODEL_OVERRIDE_CONFIG_ID, "api-claude")
                putExtra(ChatInferenceServiceIntentCodec.EXTRA_MODEL_OVERRIDE_IS_LOCAL, false)
                putExtra(ChatInferenceServiceIntentCodec.EXTRA_MODEL_OVERRIDE_DISPLAY_NAME, "Claude Sonnet")
            }

        assertEquals(
            ChatModelOverride.Api(
                configId = ApiModelConfigurationId("api-claude"),
                displayName = "Claude Sonnet",
            ),
            ChatInferenceServiceIntentCodec.getModelOverride(intent),
        )
    }

    @Test
    fun `missing override extras returns null`() {
        assertNull(ChatInferenceServiceIntentCodec.getModelOverride(Intent()))
    }
}
package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ChatModelOverridePreseedingTest {
    private val sheetAssets =
        ModelOverrideSheetAssets(
            localAssets =
                listOf(
                    LocalModelAssetUi(
                        metadataId = "local-1",
                        huggingFaceModelName = "huggingface/Qwen-3-8B",
                        friendlyName = "Qwen 3 8B",
                        providerName = "HuggingFace",
                        format = "GGUF",
                        remoteFileName = "qwen-3-8b.gguf",
                        sizeInBytes = 42L,
                        configurations = listOf(LocalModelConfigUi(id = "cfg-1", displayName = "Fast Preset")),
                    ),
                ),
            apiAssets =
                listOf(
                    ApiModelAssetUi(
                        credentialsId = "cred-1",
                        displayName = "OpenRouter",
                        provider = ApiProviderUi.OPENROUTER,
                        baseUrl = null,
                        credentialAlias = "openrouter",
                        configurations =
                            listOf(
                                ApiModelConfigUi(
                                    id = "api-cfg-1",
                                    credentialsId = "cred-1",
                                    modelId = "anthropic/claude-3.5-sonnet",
                                ),
                            ),
                    ),
                ),
            providedAssets =
                listOf(
                    ProvidedModelAssetUi(
                        modelId = "openai/gpt-5",
                        displayName = "OpenAI: GPT-5",
                    ),
                ),
        )

    @Test
    fun `Provided override maps to Provided selection when visible`() {
        val override =
            ChatModelOverride.Provided(
                configId = ProvidedModelConfigurationId("openai/gpt-5"),
                displayName = "OpenAI: GPT-5",
            )
        assertEquals(AssignmentSelection.Provided("openai/gpt-5"), override.toAssignmentSelection(sheetAssets))
    }

    @Test
    fun `Api override maps to Api selection matching preset config id`() {
        val override =
            ChatModelOverride.Api(
                configId = ApiModelConfigurationId("api-cfg-1"),
                displayName = "anthropic/claude-3.5-sonnet",
            )
        assertEquals(AssignmentSelection.Api("api-cfg-1"), override.toAssignmentSelection(sheetAssets))
    }

    @Test
    fun `Local override maps to Local selection matching preset config id`() {
        val override =
            ChatModelOverride.Local(
                configId = LocalModelConfigurationId("cfg-1"),
                displayName = "Fast Preset",
            )
        assertEquals(AssignmentSelection.Local("cfg-1"), override.toAssignmentSelection(sheetAssets))
    }

    @Test
    fun `null and stale overrides map to null`() {
        val nullOverride: ChatModelOverride? = null
        assertNull(nullOverride.toAssignmentSelection(sheetAssets))
        assertNull(
            ChatModelOverride
                .Provided(ProvidedModelConfigurationId("stale/model"), "Stale")
                .toAssignmentSelection(sheetAssets),
        )
        assertNull(
            ChatModelOverride
                .Api(ApiModelConfigurationId("stale-api"), "Stale")
                .toAssignmentSelection(sheetAssets),
        )
        assertNull(
            ChatModelOverride
                .Local(LocalModelConfigurationId("stale-local"), "Stale")
                .toAssignmentSelection(sheetAssets),
        )
    }
}

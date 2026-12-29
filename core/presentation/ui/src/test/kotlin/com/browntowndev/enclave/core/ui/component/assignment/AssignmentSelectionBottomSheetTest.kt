package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class AssignmentSelectionBottomSheetTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `S03 — Local Models and BYOK tabs are visible when both asset lists are non-empty`() {
        val localAssets =
            listOf(
                LocalModelAssetUi(
                    metadataId = "local-1",
                    huggingFaceModelName = "huggingface/Qwen-3-8B",
                    friendlyName = "Qwen 3 8B",
                    providerName = "HuggingFace",
                    format = "GGUF",
                    remoteFileName = "qwen-3-8b.gguf",
                    sizeInBytes = 42L,
                    configurations =
                        listOf(
                            LocalModelConfigUi(
                                id = "cfg-1",
                                displayName = "Fast Preset",
                            ),
                        ),
                ),
            )
        val apiAssets =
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
            )

        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Other",
                localAssets = localAssets,
                apiAssets = apiAssets,
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Local Models").assertIsDisplayed()
        composeExtension.onNodeWithText("BYOK").assertIsDisplayed()
    }

    @Test
    fun `F2 — stale Provided preselection does not enable Confirm until a visible row is tapped`() {
        var emitted: AssignmentSelection? = null
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Main",
                localAssets = emptyList(),
                apiAssets = emptyList(),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                providedAssets =
                    listOf(
                        ProvidedModelAssetUi(
                            modelId = "openai/gpt-5",
                            displayName = "OpenAI: GPT-5",
                            isMultimodal = true,
                        ),
                    ),
                // Stale id: not a member of providedAssets (hidden-tab case).
                selectedProvidedModelId = "stale/model",
                onDismiss = {},
                onSelect = { emitted = it },
            )
        }

        composeExtension.onNodeWithText("Confirm").assertIsNotEnabled()
        composeExtension.onNodeWithText("Runs on partner infrastructure via OpenRouter").assertIsDisplayed()

        composeExtension.onNodeWithText("OpenAI: GPT-5").performClick()
        composeExtension.onNodeWithText("Confirm").assertIsEnabled().performClick()
        org.junit.jupiter.api.Assertions.assertEquals(
            AssignmentSelection.Provided("openai/gpt-5"),
            emitted,
        )
    }

    @Test
    fun `F2 — Provided preselection with hidden tab (signed-out) does not enable Confirm`() {
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Main",
                localAssets = emptyList(),
                apiAssets = emptyList(),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                providedAssets = emptyList(),
                selectedProvidedModelId = "openai/gpt-5",
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Confirm").assertIsNotEnabled()
    }

    @Test
    fun `Enclave Cloud tab label replaces Provided Models and partner line shows on selection`() {
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Other",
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
                apiAssets = emptyList(),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                providedAssets =
                    listOf(
                        ProvidedModelAssetUi(
                            modelId = "openai/gpt-5",
                            displayName = "OpenAI: GPT-5",
                            isMultimodal = true,
                        ),
                    ),
                selectedProvidedModelId = null,
                initialTab = AssignmentSelectionTab.Provided,
                onDismiss = {},
                onSelect = {},
            )
        }

        // Tab label and card footer both read "Enclave Cloud".
        composeExtension.onAllNodesWithText("Enclave Cloud")[0].assertIsDisplayed()
        composeExtension.onNodeWithText("Provided Models").assertDoesNotExist()
        composeExtension.onNodeWithText("Runs on partner infrastructure via OpenRouter").assertIsDisplayed()
    }

    @Test
    fun `chat chrome shows Enclave Cloud first with counts, partner line, badges, search, and sort`() {
        composeExtension.setContent {
            androidx.compose.foundation.layout.Box(
                modifier =
                    Modifier
                        .width(400.dp)
                        .height(900.dp),
            ) {
            AssignmentSelectionContent(
                slotLabel = "Other",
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
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                providedAssets =
                    listOf(
                        ProvidedModelAssetUi(
                            modelId = "openai/gpt-5",
                            displayName = "OpenAI: GPT-5",
                            isMultimodal = true,
                            supportsReasoning = true,
                        ),
                        ProvidedModelAssetUi(
                            modelId = "deepseek/deepseek-chat-v3.1",
                            displayName = "DeepSeek: DeepSeek V3.1",
                        ),
                    ),
                initialTab = AssignmentSelectionTab.Provided,
                chrome = AssignmentPickerChrome.Chat,
                onDismiss = {},
                onSelect = {},
            )
            }
        }

        composeExtension.onNodeWithText("Enclave Cloud (2)", substring = true).assertIsDisplayed()
        composeExtension.onNodeWithText("BYOK (1)", substring = true).assertIsDisplayed()
        composeExtension.onNodeWithText("Local (1)", substring = true).assertIsDisplayed()
        composeExtension.onNodeWithText("Runs on partner infrastructure via OpenRouter").assertIsDisplayed()
        composeExtension.onNodeWithText("Search models").assertIsDisplayed()
        composeExtension.onNodeWithText("Name").assertIsDisplayed()
        composeExtension.onNodeWithText("Price").assertIsDisplayed()
        composeExtension.onNodeWithText("Context").assertIsDisplayed()

        // Name sort puts DeepSeek first; the GPT-5 row (index 2) sits below the
        // fold under the search/sort chrome, so scroll the list to compose it.
        composeExtension.onAllNodes(hasScrollAction()).onLast().performScrollToIndex(2)
        composeExtension.onNodeWithText("OpenAI: GPT-5", useUnmergedTree = true).assertExists()
        composeExtension.onNodeWithText("Vision", useUnmergedTree = true).assertExists()
        composeExtension.onNodeWithText("Reasoning", useUnmergedTree = true).assertExists()

        composeExtension.onNode(hasSetTextAction()).performTextInput("deepseek-chat")
        composeExtension.onNodeWithText("DeepSeek: DeepSeek V3.1", useUnmergedTree = true).assertExists()
        composeExtension.onNodeWithText("OpenAI: GPT-5", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `S15 — Empty state shows no options message and Confirm is disabled`() {
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Other",
                localAssets = emptyList(),
                apiAssets = emptyList(),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("No options available.").assertIsDisplayed()
        composeExtension.onNodeWithText("Confirm").assertIsNotEnabled()
    }

    @Test
    fun `ENC-1142 — Provided preselection enables Confirm and selects only the active top-level row`() {
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Other",
                localAssets = emptyList(),
                apiAssets = emptyList(),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                providedAssets =
                    listOf(
                        ProvidedModelAssetUi(modelId = "openai/gpt-5", displayName = "OpenAI: GPT-5"),
                        ProvidedModelAssetUi(modelId = "anthropic/claude-sonnet-4.5", displayName = "Anthropic: Claude Sonnet 4.5"),
                    ),
                initialSelection = AssignmentSelection.Provided("openai/gpt-5"),
                initialTab = AssignmentSelectionTab.Provided,
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Confirm").assertIsEnabled()
        composeExtension.onNodeWithText("OpenAI: GPT-5").assertIsSelected()
        composeExtension.onNodeWithText("Anthropic: Claude Sonnet 4.5").assertIsNotSelected()

        composeExtension.onNodeWithText("Anthropic: Claude Sonnet 4.5").performClick()
        composeExtension.onNodeWithText("Anthropic: Claude Sonnet 4.5").assertIsSelected()
        composeExtension.onNodeWithText("OpenAI: GPT-5").assertIsNotSelected()
    }

    @Test
    fun `ENC-1142 — Api preselection enables Confirm and selects matching top-level and preset rows`() {
        val apiAssets =
            listOf(
                ApiModelAssetUi(
                    credentialsId = "cred-1",
                    displayName = "OpenRouter",
                    provider = ApiProviderUi.OPENROUTER,
                    baseUrl = null,
                    credentialAlias = "openrouter",
                    configurations =
                        listOf(
                            ApiModelConfigUi(id = "api-cfg-1", credentialsId = "cred-1", modelId = "anthropic/claude-3.5-sonnet"),
                            ApiModelConfigUi(id = "api-cfg-2", credentialsId = "cred-1", modelId = "openai/gpt-4.1"),
                        ),
                ),
                ApiModelAssetUi(
                    credentialsId = "cred-2",
                    displayName = "OpenAI Direct",
                    provider = ApiProviderUi.OPENAI,
                    baseUrl = null,
                    credentialAlias = "openai",
                    configurations = listOf(ApiModelConfigUi(id = "api-cfg-3", credentialsId = "cred-2", modelId = "gpt-4o")),
                ),
            )
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Other",
                localAssets = emptyList(),
                apiAssets = apiAssets,
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                initialSelection = AssignmentSelection.Api("api-cfg-1"),
                initialTab = AssignmentSelectionTab.Api,
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Confirm").assertIsEnabled()
        composeExtension.onNodeWithText("OpenRouter").assertIsSelected()
        composeExtension.onNodeWithText("OpenAI Direct").assertIsNotSelected()

        composeExtension.onNodeWithText("OpenRouter").performClick()
        composeExtension.onNodeWithText("anthropic/claude-3.5-sonnet").assertIsSelected()
        composeExtension.onNodeWithText("openai/gpt-4.1").assertIsNotSelected()
    }

    @Test
    fun `ENC-1142 — Local preselection enables Confirm and selects matching top-level and preset rows`() {
        val localAssets =
            listOf(
                LocalModelAssetUi(
                    metadataId = "local-1",
                    huggingFaceModelName = "huggingface/Qwen-3-8B",
                    friendlyName = "Qwen 3 8B",
                    providerName = "HuggingFace",
                    format = "GGUF",
                    remoteFileName = "qwen-3-8b.gguf",
                    sizeInBytes = 42L,
                    configurations =
                        listOf(
                            LocalModelConfigUi(id = "cfg-1", displayName = "Fast Preset"),
                            LocalModelConfigUi(id = "cfg-2", displayName = "Quality Preset"),
                        ),
                ),
                LocalModelAssetUi(
                    metadataId = "local-2",
                    huggingFaceModelName = "huggingface/Llama-3.2-3B",
                    friendlyName = "Llama 3.2 3B",
                    providerName = "HuggingFace",
                    format = "GGUF",
                    remoteFileName = "llama-3.2-3b.gguf",
                    sizeInBytes = 24L,
                    configurations = listOf(LocalModelConfigUi(id = "cfg-3", displayName = "Balanced Preset")),
                ),
            )
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Other",
                localAssets = localAssets,
                apiAssets = emptyList(),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                initialSelection = AssignmentSelection.Local("cfg-1"),
                initialTab = AssignmentSelectionTab.Local,
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Confirm").assertIsEnabled()
        composeExtension.onNodeWithText("Qwen 3 8B").assertIsSelected()
        composeExtension.onNodeWithText("Llama 3.2 3B").assertIsNotSelected()

        composeExtension.onNodeWithText("Qwen 3 8B").performClick()
        composeExtension.onNodeWithText("Fast Preset").assertIsSelected()
        composeExtension.onNodeWithText("Quality Preset").assertIsNotSelected()
    }

    @Test
    fun `ENC-1142 — stale Api preselection does not enable Confirm`() {
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Other",
                localAssets = emptyList(),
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
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                initialSelection = AssignmentSelection.Api("stale-api"),
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Confirm").assertIsNotEnabled()
        composeExtension.onNodeWithText("OpenRouter").assertIsNotSelected()
    }

    @Test
    fun `ENC-1142 — stale Local preselection does not enable Confirm`() {
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Other",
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
                apiAssets = emptyList(),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                initialSelection = AssignmentSelection.Local("stale-cfg"),
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Confirm").assertIsNotEnabled()
        composeExtension.onNodeWithText("Qwen 3 8B").assertIsNotSelected()
    }

    @Test
    fun `ENC-1271 — headerTitle override replaces the Assign Model title`() {
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Other",
                headerTitle = "Choose Model",
                localAssets = emptyList(),
                apiAssets = emptyList(),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Choose Model").assertIsDisplayed()
        composeExtension.onNodeWithText("Assign Model to Other").assertDoesNotExist()
    }

    @Test
    fun `ENC-1271 — default header title stays Assign Model to slotLabel`() {
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Main",
                localAssets = emptyList(),
                apiAssets = emptyList(),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Assign Model to Main").assertIsDisplayed()
    }

    private fun ttsAssets() =
        listOf(
            TtsProviderAssetUi(
                id = "grok-tts-1",
                displayName = "Grok TTS",
                provider = ApiProviderUi.XAI,
                voiceName = "eve",
            ),
            TtsProviderAssetUi(
                id = "grok-tts-2",
                displayName = "Grok TTS Fast",
                provider = ApiProviderUi.XAI,
                voiceName = "ara",
            ),
            TtsProviderAssetUi(
                id = "provided-tts",
                displayName = "Enclave Cloud",
                provider = ApiProviderUi.PROVIDED,
                voiceName = "",
            ),
        )

    @Test
    fun `ENC-1311 — tapping a preset-bearing provider row opens its preset list and selection happens on a preset`() {
        var emitted: AssignmentSelection? = null
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Text-to-Speech",
                localAssets = emptyList(),
                apiAssets = emptyList(),
                ttsAssets = ttsAssets(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                initialTab = AssignmentSelectionTab.Tts,
                onDismiss = {},
                onSelect = { emitted = it },
            )
        }

        // Provider rows advertise their preset counts; tapping one navigates
        // instead of selecting, so Confirm stays disabled until a preset tap.
        composeExtension.onNodeWithText("2 Preset(s) available").assertIsDisplayed()
        composeExtension.onNodeWithText("1 Preset(s) available").assertIsDisplayed()
        composeExtension.onNodeWithText("xAI").performClick()
        composeExtension.onNodeWithText("Confirm").assertIsNotEnabled()

        composeExtension.onNodeWithText("Presets").assertIsDisplayed()
        composeExtension.onNodeWithText("Grok TTS").assertIsDisplayed()
        composeExtension.onNodeWithText("Grok TTS Fast").assertIsDisplayed()

        composeExtension.onNodeWithText("Grok TTS Fast").performClick()
        composeExtension.onNodeWithText("Grok TTS Fast").assertIsSelected()
        composeExtension.onNodeWithText("Confirm").assertIsEnabled().performClick()
        org.junit.jupiter.api.Assertions.assertEquals(
            AssignmentSelection.Tts("grok-tts-2"),
            emitted,
        )
    }

    @Test
    fun `ENC-1311 — Enclave Cloud provider row opens its preset list and Confirm emits the synthetic TTS selection`() {
        var emitted: AssignmentSelection? = null
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Text-to-Speech",
                localAssets = emptyList(),
                apiAssets = emptyList(),
                ttsAssets = ttsAssets(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                initialTab = AssignmentSelectionTab.Tts,
                onDismiss = {},
                onSelect = { emitted = it },
            )
        }

        composeExtension.onNodeWithText("Enclave Cloud").performClick()
        composeExtension.onNodeWithText("Presets").assertIsDisplayed()

        // Header title, preset label, and preset subtitle all read
        // "Enclave Cloud" for the synthetic asset; click the preset card
        // (the clickable node carrying the text).
        composeExtension.onAllNodes(hasText("Enclave Cloud") and hasClickAction()).onLast().performClick()
        composeExtension.onNodeWithText("Confirm").assertIsEnabled().performClick()
        org.junit.jupiter.api.Assertions.assertEquals(
            AssignmentSelection.Tts("provided-tts"),
            emitted,
        )
    }

    @Test
    fun `ENC-1311 — sheet failure message renders inside the sheet while the provider list is open`() {
        composeExtension.setContent {
            AssignmentSelectionContent(
                slotLabel = "Text-to-Speech",
                localAssets = emptyList(),
                apiAssets = emptyList(),
                ttsAssets = ttsAssets(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                initialTab = AssignmentSelectionTab.Tts,
                errorMessage = "Failed to update Text-to-Speech model",
                onDismiss = {},
                onSelect = {},
            )
        }

        composeExtension.onNodeWithText("Failed to update Text-to-Speech model").assertIsDisplayed()
        composeExtension.onNodeWithText("xAI").assertIsDisplayed()
    }
}

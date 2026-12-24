package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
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
}

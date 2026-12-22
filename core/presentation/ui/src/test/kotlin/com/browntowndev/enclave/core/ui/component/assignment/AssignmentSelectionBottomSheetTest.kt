package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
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
    fun `S03 — Local Models and API Models tabs are visible when both asset lists are non-empty`() {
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
        composeExtension.onNodeWithText("API Models").assertIsDisplayed()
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

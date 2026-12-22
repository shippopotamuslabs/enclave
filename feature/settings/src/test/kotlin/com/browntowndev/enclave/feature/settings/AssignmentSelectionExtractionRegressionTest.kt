package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class AssignmentSelectionExtractionRegressionTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `S14 — Assignment sheet header title, tab labels, and buttons render correctly`() {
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
                    provider = ApiProvider.OPENROUTER.toAssignmentUi(),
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
                slotLabel = "Main",
                localAssets = localAssets,
                apiAssets = apiAssets,
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
                onDismiss = {},
                onSelect = { _, _, _, _, _ -> },
            )
        }

        composeExtension.onNodeWithText("Assign Model to Main").assertIsDisplayed()
        composeExtension.onNodeWithText("Local Models").assertIsDisplayed()
        composeExtension.onNodeWithText("API Models").assertIsDisplayed()
        composeExtension.onNodeWithText("Cancel").assertIsDisplayed()
        composeExtension.onNodeWithText("Confirm").assertIsDisplayed()
    }
}

package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenAiApiModeUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ContextConfiguration
import com.browntowndev.enclave.core.ui.component.byok.CredentialsConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.IncludeReasoningContentOnRequestSwitch
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterRoutingSection
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ByokConfigureFormsTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun contextConfiguration_withoutMaxTokens_displaysContextWindowField() {
        composeExtension.setContent {
            EnclaveTheme {
                ContextConfiguration(
                    config = ApiModelConfigUi(contextWindow = "200000"),
                    hasReadonlyContextWindow = false,
                    supportsMaxTokens = false,
                    onConfigChange = {},
                )
            }
        }

        composeExtension.onNodeWithTag("ApiContextWindowField", useUnmergedTree = true).assertIsDisplayed()
        composeExtension.onNodeWithText("200000", useUnmergedTree = true).assertIsDisplayed()
        composeExtension.onNodeWithTag("ApiMaxTokensField", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun contextConfiguration_withMaxTokens_displaysBothFields() {
        composeExtension.setContent {
            EnclaveTheme {
                ContextConfiguration(
                    config = ApiModelConfigUi(contextWindow = "128000", maxTokens = "4096"),
                    hasReadonlyContextWindow = false,
                    supportsMaxTokens = true,
                    onConfigChange = {},
                )
            }
        }

        composeExtension.onNodeWithTag("ApiContextWindowField", useUnmergedTree = true).assertIsDisplayed()
        composeExtension.onNodeWithTag("ApiMaxTokensField", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun openRouterRoutingSection_withCanSelectTargetProvider_isClickableAndTriggersCallback() {
        var onShowProvidersSheetCalled = false
        composeExtension.setContent {
            EnclaveTheme {
                OpenRouterRoutingSection(
                    routing = OpenRouterRoutingConfiguration().toAssignmentUi(),
                    onRoutingChange = {},
                    canSelectTargetProvider = true,
                    onShowProvidersSheet = { onShowProvidersSheetCalled = true },
                )
            }
        }

        composeExtension
            .onNodeWithTag("OpenRouterPreferredProviderBox", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()

        assert(onShowProvidersSheetCalled)
    }

    @Test
    fun openRouterRoutingSection_withoutCanSelectTargetProvider_isNotClickableAndDoesNotTriggerCallback() {
        var onShowProvidersSheetCalled = false
        composeExtension.setContent {
            EnclaveTheme {
                OpenRouterRoutingSection(
                    routing = OpenRouterRoutingConfiguration().toAssignmentUi(),
                    onRoutingChange = {},
                    canSelectTargetProvider = false,
                    onShowProvidersSheet = { onShowProvidersSheetCalled = true },
                )
            }
        }

        composeExtension
            .onNodeWithTag("OpenRouterPreferredProviderBox", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()

        assert(!onShowProvidersSheetCalled)
    }

    private fun credentialsAsset(
        provider: ApiProviderUi = ApiProviderUi.OPENAI,
        mode: OpenAiApiModeUi = OpenAiApiModeUi.RESPONSES,
        baseUrl: String? = null,
    ) = ApiModelAssetUi(
        credentialsId = "",
        displayName = "Main",
        provider = provider,
        baseUrl = baseUrl,
        credentialAlias = "",
        configurations = emptyList(),
        openaiApiMode = mode,
    )

    private fun setCredentialsForm(
        asset: ApiModelAssetUi,
        onAssetChange: (ApiModelAssetUi) -> Unit,
        baseUrlEnabled: Boolean = true,
        testConnectionHint: String? = null,
    ) {
        composeExtension.setContent {
            EnclaveTheme {
                CredentialsConfigurationForm(
                    asset = asset,
                    reusableCredentials = emptyList(),
                    selectedReusableCredential = null,
                    apiKey = "sk-test",
                    connectionTestStatus = ApiConnectionTestStatus.IDLE,
                    onAssetChange = onAssetChange,
                    onApiKeyChange = {},
                    onSelectReusableCredential = {},
                    onTestConnection = {},
                    baseUrlEnabled = baseUrlEnabled,
                    testConnectionHint = testConnectionHint,
                )
            }
        }
    }

    @Test
    fun credentialsForm_openAiPasteResponsesSuffix_stripsUrlAndSelectsResponses() {
        var captured: ApiModelAssetUi? = null
        setCredentialsForm(
            asset = credentialsAsset(mode = OpenAiApiModeUi.CHAT_COMPLETIONS),
            onAssetChange = { captured = it },
        )

        composeExtension
            .onAllNodes(hasSetTextAction(), useUnmergedTree = true)[0]
            .performTextInput("https://proxy.example.test/v1/responses")

        assert(captured?.baseUrl == "https://proxy.example.test/v1")
        assert(captured?.openaiApiMode == OpenAiApiModeUi.RESPONSES)
    }

    @Test
    fun credentialsForm_openAiPasteChatCompletionsSuffix_stripsUrlAndSelectsChatCompletions() {
        var captured: ApiModelAssetUi? = null
        setCredentialsForm(
            asset = credentialsAsset(),
            onAssetChange = { captured = it },
        )

        composeExtension
            .onAllNodes(hasSetTextAction(), useUnmergedTree = true)[0]
            .performTextInput("https://proxy.example.test/v1/chat/completions")

        assert(captured?.baseUrl == "https://proxy.example.test/v1")
        assert(captured?.openaiApiMode == OpenAiApiModeUi.CHAT_COMPLETIONS)
    }

    @Test
    fun credentialsForm_tappingChatCompletionsSegment_selectsChatCompletions() {
        var captured: ApiModelAssetUi? = null
        setCredentialsForm(
            asset = credentialsAsset(),
            onAssetChange = { captured = it },
        )

        composeExtension.onNodeWithText("Chat Completions", useUnmergedTree = true).performClick()

        assert(captured?.openaiApiMode == OpenAiApiModeUi.CHAT_COMPLETIONS)
    }

    @Test
    fun credentialsForm_baseUrlFieldEnabledState_andEndpointToggleVisibility_followProvider() {
        setCredentialsForm(asset = credentialsAsset(), onAssetChange = {})

        composeExtension.onAllNodes(hasSetTextAction(), useUnmergedTree = true)[0].assertIsEnabled()
        composeExtension.onNodeWithText("Endpoint API", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun credentialsForm_googleAsset_hidesEndpointToggle_andDisabledBaseUrlStaysDisabled() {
        setCredentialsForm(
            asset = credentialsAsset(provider = ApiProviderUi.GOOGLE),
            onAssetChange = {},
            baseUrlEnabled = false,
        )

        val anyNode = androidx.compose.ui.test.SemanticsMatcher("any") { true }
        val allNodes = composeExtension.onAllNodes(anyNode, useUnmergedTree = true).fetchSemanticsNodes()
        val baseUrlIndex =
            allNodes.indexOfFirst { node ->
                val editable =
                    runCatching { node.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText] }
                        .getOrNull()
                editable != null && editable.text.isEmpty()
            }
        assert(baseUrlIndex >= 0)
        composeExtension.onAllNodes(anyNode, useUnmergedTree = true)[baseUrlIndex].assertIsNotEnabled()
        composeExtension.onAllNodesWithText("Endpoint API", useUnmergedTree = true)[0].assertDoesNotExist()
    }

    @Test
    fun credentialsForm_testConnectionHint_disablesTestButtonAndShowsHint() {
        setCredentialsForm(
            asset = credentialsAsset(),
            onAssetChange = {},
            testConnectionHint = "Save URL changes to test.",
        )

        composeExtension.onNodeWithText("Save URL changes to test.", useUnmergedTree = true).assertIsDisplayed()
        composeExtension.onNodeWithText("Test").assertIsNotEnabled()
    }

    @Test
    fun credentialsForm_withoutTestConnectionHint_testButtonStaysEnabled() {
        setCredentialsForm(asset = credentialsAsset(), onAssetChange = {})

        composeExtension.onNodeWithText("Test").assertIsEnabled()
        composeExtension.onNodeWithText("Save URL changes to test.", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun includeReasoningContentOnRequestSwitch_displaysToggleLabel() {
        composeExtension.setContent {
            EnclaveTheme {
                IncludeReasoningContentOnRequestSwitch(
                    checked = false,
                    onCheckedChange = {},
                )
            }
        }

        composeExtension.onNodeWithText("Include reasoning content on request").assertIsDisplayed()
    }
}

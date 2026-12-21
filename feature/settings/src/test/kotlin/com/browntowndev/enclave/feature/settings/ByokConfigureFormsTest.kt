package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.byok.ContextConfiguration
import com.browntowndev.enclave.core.ui.component.byok.IncludeReasoningContentOnRequestSwitch
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterRoutingSection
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
        composeExtension.rule.setContent {
            EnclaveTheme {
                ContextConfiguration(
                    config = ApiModelConfigUi(contextWindow = "200000"),
                    hasReadonlyContextWindow = false,
                    supportsMaxTokens = false,
                    onConfigChange = {},
                )
            }
        }

        composeExtension.rule.onNodeWithTag("ApiContextWindowField", useUnmergedTree = true).assertIsDisplayed()
        composeExtension.rule.onNodeWithText("200000", useUnmergedTree = true).assertIsDisplayed()
        composeExtension.rule.onNodeWithTag("ApiMaxTokensField", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun contextConfiguration_withMaxTokens_displaysBothFields() {
        composeExtension.rule.setContent {
            EnclaveTheme {
                ContextConfiguration(
                    config = ApiModelConfigUi(contextWindow = "128000", maxTokens = "4096"),
                    hasReadonlyContextWindow = false,
                    supportsMaxTokens = true,
                    onConfigChange = {},
                )
            }
        }

        composeExtension.rule.onNodeWithTag("ApiContextWindowField", useUnmergedTree = true).assertIsDisplayed()
        composeExtension.rule.onNodeWithTag("ApiMaxTokensField", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun openRouterRoutingSection_withCanSelectTargetProvider_isClickableAndTriggersCallback() {
        var onShowProvidersSheetCalled = false
        composeExtension.rule.setContent {
            EnclaveTheme {
                OpenRouterRoutingSection(
                    routing = OpenRouterRoutingConfiguration().toAssignmentUi(),
                    onRoutingChange = {},
                    canSelectTargetProvider = true,
                    onShowProvidersSheet = { onShowProvidersSheetCalled = true }
                )
            }
        }

        composeExtension.rule.onNodeWithTag("OpenRouterPreferredProviderBox", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()

        assert(onShowProvidersSheetCalled)
    }

    @Test
    fun openRouterRoutingSection_withoutCanSelectTargetProvider_isNotClickableAndDoesNotTriggerCallback() {
        var onShowProvidersSheetCalled = false
        composeExtension.rule.setContent {
            EnclaveTheme {
                OpenRouterRoutingSection(
                    routing = OpenRouterRoutingConfiguration().toAssignmentUi(),
                    onRoutingChange = {},
                    canSelectTargetProvider = false,
                    onShowProvidersSheet = { onShowProvidersSheetCalled = true }
                )
            }
        }

        composeExtension.rule.onNodeWithTag("OpenRouterPreferredProviderBox", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()

        assert(!onShowProvidersSheetCalled)
    }

    @Test
    fun includeReasoningContentOnRequestSwitch_displaysToggleLabel() {
        composeExtension.rule.setContent {
            EnclaveTheme {
                IncludeReasoningContentOnRequestSwitch(
                    checked = false,
                    onCheckedChange = {},
                )
            }
        }

        composeExtension.rule.onNodeWithText("Include reasoning content on request").assertIsDisplayed()
    }
}

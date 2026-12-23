package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class LocalModelConfigureScreenTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun saveButton_isVisible_forEditablePreset() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                isSystemPreset = false,
                                displayName = "Custom Preset",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = "GGUF",
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        // Using a test tag that will be added in implementation
        composeExtension.onNodeWithTag("SaveButton").assertIsDisplayed()
    }

    @Test
    fun saveButton_isHidden_forSystemPreset() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                isSystemPreset = true,
                                displayName = "System Preset",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = "GGUF",
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        composeExtension.onNodeWithTag("SaveButton").assertDoesNotExist()
    }

    @Test
    fun saveButton_isEnabled_withValidData() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                isSystemPreset = false,
                                displayName = "Valid Name",
                                contextWindow = "4096",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = "GGUF",
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        composeExtension.onNodeWithTag("SaveButton").assertIsEnabled()
    }

    @Test
    fun saveButton_isDisabled_withEmptyName() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                isSystemPreset = false,
                                displayName = "",
                                contextWindow = "4096",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = "GGUF",
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        composeExtension.onNodeWithTag("SaveButton").assertIsNotEnabled()
    }

    @Test
    fun saveButton_isDisabled_withEmptyContextWindow() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                isSystemPreset = false,
                                displayName = "Valid Name",
                                contextWindow = "",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = "GGUF",
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        composeExtension.onNodeWithTag("SaveButton").assertIsNotEnabled()
    }

    @Test
    fun displayNameField_isDisabled_forSystemPreset() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                isSystemPreset = true,
                                displayName = "System Default",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = "GGUF",
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        composeExtension.onNodeWithTag("DisplayNameField").assertIsNotEnabled()
    }

    @Test
    fun thinkingSwitch_isDisabled_forSystemPreset() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                isSystemPreset = true,
                                displayName = "System Default",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = "GGUF",
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        // ENC-1069: the toggle row carries merged toggleable semantics, so the
        // switch node is located in the unmerged tree; the assertion is unchanged.
        composeExtension.onNodeWithTag("ThinkingSwitch", useUnmergedTree = true).assertIsNotEnabled()
    }

    @Test
    fun configValues_displayedFromDraft_notDefaults() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                isSystemPreset = false,
                                displayName = "Creative",
                                contextWindow = "8192",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = "GGUF",
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        composeExtension.onNodeWithTag("DisplayNameField").assertIsDisplayed()
        composeExtension.onNodeWithText("Creative", useUnmergedTree = true).assertExists()
        composeExtension.onNodeWithTag("ContextWindowField", useUnmergedTree = true).assertExists()
        composeExtension.onNodeWithText("8192", useUnmergedTree = true).assertExists()
    }

    @Test
    fun reasoningBudgetField_isVisible_forGgufWhenThinkingEnabled() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                displayName = "Reasoning",
                                thinkingEnabled = true,
                                reasoningBudget = "1024",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = MODEL_FORMAT_GGUF,
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        composeExtension.onNodeWithTag("ReasoningBudgetField").assertExists()
        composeExtension.onNodeWithText("1024", useUnmergedTree = true).assertExists()
    }

    @Test
    fun reasoningBudgetField_isHidden_forLiteRtWhenThinkingEnabled() {
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                displayName = "Reasoning",
                                thinkingEnabled = true,
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = MODEL_FORMAT_LITERT,
                    onNavigateBack = {},
                    onConfigChange = {},
                    onSave = {},
                )
            }
        }

        composeExtension.onNodeWithTag("ReasoningBudgetField").assertDoesNotExist()
    }

    @Test
    fun reasoningBudget_defaultsTo25Percent_whenThinkingToggledOn() {
        var updatedConfig: LocalModelConfigUi? = null
        val uiState =
            SettingsUiState(
                localModelEditor =
                    LocalModelEditorUiState(
                        configDraft =
                            LocalModelConfigUi(
                                displayName = "Reasoning",
                                thinkingEnabled = false,
                                reasoningBudget = "",
                                contextWindow = "8000",
                            ),
                    ),
            )

        composeExtension.setContent {
            EnclaveTheme {
                LocalModelConfigureScreen(
                    uiState = uiState,
                    modelFormat = MODEL_FORMAT_GGUF,
                    onNavigateBack = {},
                    onConfigChange = { updatedConfig = it },
                    onSave = {},
                )
            }
        }

        composeExtension.onNodeWithTag("ThinkingRow").performScrollTo().performClick()
        assertNotNull(updatedConfig)
        assertEquals(true, updatedConfig?.thinkingEnabled)
        assertEquals("2000", updatedConfig?.reasoningBudget)
    }
}

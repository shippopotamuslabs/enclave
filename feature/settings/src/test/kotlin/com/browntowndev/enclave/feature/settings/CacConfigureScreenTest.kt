package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Tag("slow")
class CacConfigureScreenTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `empty editor renders blank fields with save disabled`() {
        composeTestRule.setContent {
            EnclaveTheme {
                CacConfigureScreen(
                    editorState = CacEditorUiState(),
                    onNavigateBack = {},
                    onCacUrlChange = {},
                    onCacPasswordChange = {},
                    onCacDefaultEnvironmentChange = {},
                    onCacProjectChange = {},
                    onClearCacMcpPassword = {},
                    onTestCacConnection = {},
                    onRemoveCacSettings = {},
                    onSaveCacSettings = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Daemon URL").assertIsDisplayed()
        composeTestRule.onNodeWithText("MCP password").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("Use the MCP password from your daemon configuration, stored as CAC_MCP_PASSWORD.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Default environment").assertIsDisplayed()
        composeTestRule.onNodeWithText("Save connection").assertIsNotEnabled()
        composeTestRule.onAllNodesWithText("Remove configuration").assertCountEquals(0)
    }

    @Test
    fun `filled editor enables save sends success through and shows remove`() {
        val editorState = mutableStateOf(CacEditorUiState())
        var saved = false
        var removed = false
        composeTestRule.setContent {
            EnclaveTheme {
                CacConfigureScreen(
                    editorState = editorState.value,
                    onNavigateBack = {},
                    onCacUrlChange = {},
                    onCacPasswordChange = {},
                    onCacDefaultEnvironmentChange = {},
                    onCacProjectChange = {},
                    onClearCacMcpPassword = {},
                    onTestCacConnection = {},
                    onRemoveCacSettings = { onSuccess ->
                        removed = true
                        onSuccess()
                    },
                    onSaveCacSettings = { onSuccess ->
                        saved = true
                        onSuccess()
                    },
                )
            }
        }

        composeTestRule.onNodeWithText("Save connection").assertIsNotEnabled()

        editorState.value =
            CacEditorUiState(
                url = "https://daemon.example.com",
                currentPassword = "secret",
                environments = listOf("stratum"),
                defaultEnvironment = "stratum",
            )

        composeTestRule.onNodeWithText("Save connection").assertIsEnabled().performClick()
        assertTrue(saved)

        composeTestRule
            .onNodeWithText("Remove configuration")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertTrue(removed)
    }

    @Test
    fun `test button is disabled until url and password exist then fires once`() {
        val editorState = mutableStateOf(CacEditorUiState())
        var testAttempts = 0
        composeTestRule.setContent {
            EnclaveTheme {
                CacConfigureScreen(
                    editorState = editorState.value,
                    onNavigateBack = {},
                    onCacUrlChange = {},
                    onCacPasswordChange = {},
                    onCacDefaultEnvironmentChange = {},
                    onCacProjectChange = {},
                    onClearCacMcpPassword = {},
                    onTestCacConnection = { testAttempts++ },
                    onRemoveCacSettings = {},
                    onSaveCacSettings = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Test connection").assertIsNotEnabled()

        editorState.value = CacEditorUiState(url = "https://daemon.example.com", passwordPresent = true)
        composeTestRule.onNodeWithText("Test connection").assertIsEnabled().performClick()
        assertTrue(testAttempts == 1)
    }

    @Test
    fun `testing state shows the progress label disabled and success shows the check label`() {
        val editorState =
            mutableStateOf(
                CacEditorUiState(
                    url = "https://daemon.example.com",
                    passwordPresent = true,
                    connectionTestStatus = CacConnectionTestStatus.TESTING,
                ),
            )
        composeTestRule.setContent {
            EnclaveTheme {
                CacConfigureScreen(
                    editorState = editorState.value,
                    onNavigateBack = {},
                    onCacUrlChange = {},
                    onCacPasswordChange = {},
                    onCacDefaultEnvironmentChange = {},
                    onCacProjectChange = {},
                    onClearCacMcpPassword = {},
                    onTestCacConnection = {},
                    onRemoveCacSettings = {},
                    onSaveCacSettings = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Testing connection\u2026").assertIsDisplayed().assertIsNotEnabled()

        editorState.value =
            CacEditorUiState(
                url = "https://daemon.example.com",
                passwordPresent = true,
                connectionTestStatus = CacConnectionTestStatus.SUCCESS,
                environments = listOf("stratum"),
                defaultEnvironment = "stratum",
            )
        composeTestRule.onNodeWithText("Connection successful").assertIsDisplayed()
    }

    @Test
    fun `failure diagnostic renders inline next to the test button`() {
        composeTestRule.setContent {
            EnclaveTheme {
                CacConfigureScreen(
                    editorState =
                        CacEditorUiState(
                            url = "https://daemon.example.com",
                            passwordPresent = true,
                            connectionTestDiagnostic = CacConnectionDiagnosticUi.UNAUTHORIZED,
                        ),
                    onNavigateBack = {},
                    onCacUrlChange = {},
                    onCacPasswordChange = {},
                    onCacDefaultEnvironmentChange = {},
                    onCacProjectChange = {},
                    onClearCacMcpPassword = {},
                    onTestCacConnection = {},
                    onRemoveCacSettings = {},
                    onSaveCacSettings = {},
                )
            }
        }

        composeTestRule
            .onNodeWithText("MCP password rejected. Enter the CAC_MCP_PASSWORD value from the daemon configuration.")
            .performScrollTo()
            .assertIsDisplayed()
    }
}

package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.components.InputBar
import com.browntowndev.enclave.feature.chat.components.messagelist.MessageList
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private enum class ChatEmptyStateUiScene {
    UNCONFIGURED_EMPTY_MESSAGES,
    UNCONFIGURED_INPUT_BAR,
    UNCONFIGURED_EXISTING_HISTORY,
}

@RunWith(RobolectricTestRunner::class)
@Config(instrumentedPackages = ["androidx.loader.content"])
@Tag("slow")
class ChatUnconfiguredEmptyStateUiTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun unconfiguredChatState_rendersConfigurePromptDisabledInputBarAndPreservesHistory() {
        var scene by mutableStateOf(ChatEmptyStateUiScene.UNCONFIGURED_EMPTY_MESSAGES)
        var emptySettingsOpened = false
        var barSettingsOpened = false
        val existingMessages =
            listOf(
                ChatMessage(
                    id = "msg-1",
                    chatId = "chat-1",
                    role = MessageRole.User,
                    content = ContentUi(text = "Archived conversation message"),
                    formattedTimestamp = "10:00 AM",
                ),
            )

        composeTestRule.setContent {
            EnclaveTheme {
                when (scene) {
                    ChatEmptyStateUiScene.UNCONFIGURED_EMPTY_MESSAGES ->
                        MessageList(
                            messages = emptyList(),
                            hasActiveIndicator = false,
                            isChatModelConfigured = false,
                            onNavigateToSettings = { emptySettingsOpened = true },
                        )
                    ChatEmptyStateUiScene.UNCONFIGURED_INPUT_BAR ->
                        InputBar(
                            inputText = "",
                            speechState = ChatSpeechStateUi.Idle,
                            selectedImageUris = emptyList(),
                            selectedFileName = null,
                            isPhotoAttachmentEnabled = false,
                            photoAttachmentMaxItems = 1,
                            photoAttachmentDisabledReason = null,
                            isGenerating = false,
                            canStop = true,
                            isChatModelConfigured = false,
                            onInputChange = {},
                            onSend = {},
                            onStopGenerating = {},
                            onImageAttach = {},
                            onFileAttach = {},
                            onClearImage = {},
                            onClearFile = {},
                            onMicClick = {},
                            onNavigateToSettings = { barSettingsOpened = true },
                        )
                    ChatEmptyStateUiScene.UNCONFIGURED_EXISTING_HISTORY ->
                        MessageList(
                            messages = existingMessages,
                            hasActiveIndicator = false,
                            isChatModelConfigured = false,
                            onNavigateToSettings = {},
                        )
                }
            }
        }

        composeTestRule.onNodeWithText(CHAT_UNCONFIGURED_TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText(CHAT_UNCONFIGURED_BODY).assertIsDisplayed()
        composeTestRule.onNodeWithText(CHAT_UNCONFIGURED_CTA).performClick()
        assertTrue(emptySettingsOpened)

        scene = ChatEmptyStateUiScene.UNCONFIGURED_INPUT_BAR
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(CHAT_UNCONFIGURED_INPUT_HINT).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Voice input").assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription(CHAT_UNCONFIGURED_CTA).performClick()
        assertTrue(barSettingsOpened)

        scene = ChatEmptyStateUiScene.UNCONFIGURED_EXISTING_HISTORY
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Archived conversation message").assertIsDisplayed()
        composeTestRule.onAllNodesWithText(CHAT_UNCONFIGURED_TITLE).assertCountEquals(0)
    }
}

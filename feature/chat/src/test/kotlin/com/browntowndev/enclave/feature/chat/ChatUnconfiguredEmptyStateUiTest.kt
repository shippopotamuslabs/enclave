package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.components.InputBar
import com.browntowndev.enclave.feature.chat.components.messagelist.MessageList
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

private enum class ChatEmptyStateUiScene {
    UNCONFIGURED_EMPTY_MESSAGES,
    UNCONFIGURED_BLOCKED_INPUT_BAR,
    UNCONFIGURED_EXISTING_HISTORY,
    UNKNOWN_EMPTY_MESSAGES,
}

@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class ChatUnconfiguredEmptyStateUiTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun unconfiguredChatState_rendersConfigurePromptDisablesSendAndPreservesHistory(): TestResult =
        runComposeUiTest {
            var scene by mutableStateOf(ChatEmptyStateUiScene.UNCONFIGURED_EMPTY_MESSAGES)
            var emptySettingsOpened = false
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

            setContent {
                EnclaveTheme {
                    when (scene) {
                        ChatEmptyStateUiScene.UNCONFIGURED_EMPTY_MESSAGES ->
                            MessageList(
                                messages = emptyList(),
                                hasActiveIndicator = false,
                                chatModelConfiguration = ChatModelConfigurationUi.UNCONFIGURED,
                                onNavigateToSettings = { emptySettingsOpened = true },
                            )
                        ChatEmptyStateUiScene.UNCONFIGURED_BLOCKED_INPUT_BAR ->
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
                                isGlobalInferenceBlocked = true,
                                onInputChange = {},
                                onSend = {},
                                onStopGenerating = {},
                                onImageAttach = {},
                                onFileAttach = {},
                                onClearImage = {},
                                onClearFile = {},
                                onMicClick = {},
                            )
                        ChatEmptyStateUiScene.UNCONFIGURED_EXISTING_HISTORY ->
                            MessageList(
                                messages = existingMessages,
                                hasActiveIndicator = false,
                                chatModelConfiguration = ChatModelConfigurationUi.UNCONFIGURED,
                                onNavigateToSettings = {},
                            )
                        ChatEmptyStateUiScene.UNKNOWN_EMPTY_MESSAGES ->
                            MessageList(
                                messages = emptyList(),
                                hasActiveIndicator = false,
                                chatModelConfiguration = ChatModelConfigurationUi.UNKNOWN,
                                onNavigateToSettings = {},
                            )
                    }
                }
            }

            onNodeWithText(CHAT_UNCONFIGURED_TITLE).assertIsDisplayed()
            onNodeWithText(CHAT_UNCONFIGURED_BODY).assertIsDisplayed()
            onNodeWithText(CHAT_UNCONFIGURED_CTA).performClick()
            assertTrue(emptySettingsOpened)

            scene = ChatEmptyStateUiScene.UNCONFIGURED_BLOCKED_INPUT_BAR
            waitForIdle()
            onNodeWithContentDescription("Voice input").assertIsNotEnabled()

            scene = ChatEmptyStateUiScene.UNCONFIGURED_EXISTING_HISTORY
            waitForIdle()
            onNodeWithText("Archived conversation message").assertIsDisplayed()
            onAllNodesWithText(CHAT_UNCONFIGURED_TITLE).assertCountEquals(0)

            scene = ChatEmptyStateUiScene.UNKNOWN_EMPTY_MESSAGES
            waitForIdle()
            onAllNodesWithText(CHAT_UNCONFIGURED_TITLE).assertCountEquals(0)
            onAllNodesWithText("Welcome to your Enclave").assertCountEquals(0)
            onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        }
}

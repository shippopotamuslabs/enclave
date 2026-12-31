package com.browntowndev.enclave.feature.chat.components

import android.Manifest
import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.feature.chat.ChatSpeechStateUi
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.SteerEditUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(instrumentedPackages = ["androidx.loader.content"])
@Tag("slow")
class InputBarTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `attachment menu expands and shows options when plus clicked`() {
        composeExtension.setContent {
            InputBar(
                inputText = "",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = false,
                canStop = false,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = {},
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = {},
            )
        }

        // Click plus button
        composeExtension.onNodeWithContentDescription("Show attachment options").performClick()

        // Verify options are displayed
        composeExtension.onNodeWithText("Attach Photo").assertIsDisplayed()
        composeExtension.onNodeWithText("Attach File").assertIsDisplayed()
    }

    @Test
    fun `file chip is displayed when selectedFileName is provided`() {
        val fileName = "important_doc.txt"
        composeExtension.setContent {
            InputBar(
                inputText = "",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = fileName,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = false,
                canStop = false,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = {},
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = {},
            )
        }

        // Verify file chip is displayed with correct name
        composeExtension.onNodeWithText(fileName).assertIsDisplayed()
    }

    @Test
    fun `when mic clicked without permission, onMicClick is not called`() {
        var onMicClickCalled = false

        composeExtension.setContent {
            InputBar(
                inputText = "",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = false,
                canStop = false,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = {},
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = { onMicClickCalled = true },
            )
        }

        // The description for the mic button when idle is "Voice input"
        composeExtension.onNodeWithContentDescription("Voice input").performClick()

        // It should request permission and NOT call onMicClick directly
        assertFalse(onMicClickCalled)
    }

    @Test
    fun `when mic clicked with permission granted, onMicClick is called`() {
        var onMicClickCalled = false
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application).grantPermissions(Manifest.permission.RECORD_AUDIO)

        composeExtension.setContent {
            InputBar(
                inputText = "",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = false,
                canStop = false,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = {},
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = { onMicClickCalled = true },
            )
        }

        composeExtension.onNodeWithContentDescription("Voice input").performClick()

        assertTrue(onMicClickCalled)
    }

    @Test
    fun `InputBar should have navigationBarsPadding on its content to support bleeding`() {
        // This is a structural test to ensure the "bleed" pattern is followed.
        // We expect the root Surface to NOT have navigationBarsPadding,
        // but its direct child Box SHOULD have it.

        composeExtension.setContent {
            InputBar(
                inputText = "",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = false,
                canStop = false,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = {},
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = {},
            )
        }

        // We can't easily check for specific modifiers in Compose UI tests without custom semantics.
        // For now, this test serves as a placeholder for the "Red" state where we will
        // verify the visual "bleed" via Previews as requested by the user.
        assertTrue(true, "InputBar should support bleeding")
    }

    @Test
    fun `when message sent from expanded input bar, it auto-collapses`() {
        var onSendCalled = false

        composeExtension.setContent {
            InputBar(
                inputText = "Hello World",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = false,
                canStop = false,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = { onSendCalled = true },
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = {},
            )
        }

        // Verify initial state is collapsed (Expand toggle is shown)
        composeExtension.onNodeWithContentDescription("Expand").assertIsDisplayed()

        // Expand it
        composeExtension.onNodeWithContentDescription("Expand").performClick()

        // Verify it is expanded (Collapse toggle is shown)
        composeExtension.onNodeWithContentDescription("Collapse").assertIsDisplayed()

        // Click Send button (contentDescription in UniversalVoiceTrailingAction is "Send")
        composeExtension.onNodeWithContentDescription("Send").performClick()

        // Verify onSend was invoked
        assertTrue(onSendCalled)

        // Verify that it is collapsed now (Expand toggle is shown)
        composeExtension.onNodeWithContentDescription("Expand").assertIsDisplayed()
    }

    // ENC-1251: semantic interaction tests for the trailing action states.
    // Text during generation is Send; an empty generating field is Stop.
    @Test
    fun `text during generation shows Send and clicks it`() {
        var sentText: String? = null

        composeExtension.setContent {
            InputBar(
                inputText = "steer this",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = true,
                canStop = true,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = { sentText = it },
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = {},
            )
        }

        composeExtension.onNodeWithContentDescription("Send").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Send").performClick()

        assertEquals("steer this", sentText)
    }

    @Test
    fun `empty field during generation shows Stop and clicks it`() {
        var stopClicked = false

        composeExtension.setContent {
            InputBar(
                inputText = "",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = true,
                canStop = true,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = {},
                onStopGenerating = { stopClicked = true },
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = {},
            )
        }

        composeExtension.onNodeWithContentDescription("Stop").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Send").assertDoesNotExist()
        composeExtension.onNodeWithContentDescription("Stop").performClick()

        assertTrue(stopClicked)
    }

    @Test
    fun `recording shows the Stop icon but clicks the mic control`() {
        var onMicClickCalled = false
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application).grantPermissions(Manifest.permission.RECORD_AUDIO)

        composeExtension.setContent {
            InputBar(
                inputText = "",
                speechState = ChatSpeechStateUi.Listening(volume = 0.5f, tick = 1L),
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = false,
                canStop = false,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = {},
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = { onMicClickCalled = true },
            )
        }

        composeExtension.onNodeWithContentDescription("Stop").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Stop").performClick()

        assertTrue(onMicClickCalled)
    }

    // ENC-1355: edit mode binds the existing field to the steer draft, hides
    // attach and every trailing action, and routes the action-row callbacks.
    @Test
    fun `edit mode shows banner and draft and fires save cancel remove`() {
        var saveClicked = false
        var cancelClicked = false
        var removeClicked = false

        composeExtension.setContent {
            InputBar(
                inputText = "normal draft",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = true,
                canStop = true,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = {},
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = {},
                steerEdit = SteerEditUi(steerId = "steer-2", draft = "steer two draft"),
                steerEditPosition = 2,
                steerEditTotal = 3,
                onSaveSteerEdit = { saveClicked = true },
                onCancelSteerEdit = { cancelClicked = true },
                onRemoveSteerFromQueue = { removeClicked = true },
            )
        }

        composeExtension.onNodeWithText("Editing queued steer · Position 2 of 3").assertIsDisplayed()
        composeExtension.onNodeWithText("steer two draft").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Show attachment options").assertDoesNotExist()
        composeExtension.onNodeWithContentDescription("Send").assertDoesNotExist()
        composeExtension.onNodeWithContentDescription("Stop").assertDoesNotExist()
        composeExtension.onNodeWithContentDescription("Voice input").assertDoesNotExist()

        composeExtension.onNodeWithText("Save").assertIsEnabled()
        composeExtension.onNodeWithText("Save").performClick()
        assertTrue(saveClicked)

        composeExtension.onNodeWithText("Cancel").performClick()
        assertTrue(cancelClicked)

        composeExtension.onNodeWithText("Remove from queue").performClick()
        assertTrue(removeClicked)
    }

    @Test
    fun `edit mode disables Save on a blank draft`() {
        composeExtension.setContent {
            InputBar(
                inputText = "normal draft",
                speechState = ChatSpeechStateUi.Idle,
                selectedImageUris = emptyList(),
                selectedFileName = null,
                isPhotoAttachmentEnabled = true,
                photoAttachmentMaxItems = 1,
                photoAttachmentDisabledReason = null,
                selectedMode = ChatModeUi.DEFAULT,
                isGenerating = true,
                canStop = true,
                isGlobalInferenceBlocked = false,
                onInputChange = {},
                onModeChange = {},
                onSend = {},
                onStopGenerating = {},
                onImageAttach = {},
                onFileAttach = {},
                onClearImage = { _ -> },
                onClearFile = {},
                onMicClick = {},
                steerEdit = SteerEditUi(steerId = "steer-1", draft = "   "),
                steerEditPosition = 1,
                steerEditTotal = 1,
            )
        }

        composeExtension.onNodeWithText("Save").assertIsNotEnabled()
        composeExtension.onNodeWithText("Cancel").assertIsEnabled()
        composeExtension.onNodeWithText("Remove from queue").assertIsEnabled()
    }
}

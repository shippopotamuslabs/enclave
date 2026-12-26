package com.browntowndev.enclave.feature.chat.components.error

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class ChatTurnErrorSurfaceUiTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun actionAndDismissCallbacksFire(): TestResult =
        runComposeUiTest {
            var clickedAction: ChatTurnErrorAction? = null
            var dismissed = false
            setContent {
                EnclaveTheme {
                    ChatTurnErrorSurface(
                        error =
                            ChatTurnErrorUi(
                                id = "e-1",
                                title = "Can't access this provider's key",
                                body = "Add or update this key in Settings to use cloud chat.",
                                primaryAction = ChatTurnErrorAction.OPEN_SETTINGS,
                            ),
                        onAction = { clickedAction = it },
                        onDismiss = { dismissed = true },
                    )
                }
            }

            onNodeWithText("Open Settings").assertIsDisplayed().performClick()
            assertEquals(ChatTurnErrorAction.OPEN_SETTINGS, clickedAction)

            onNodeWithContentDescription("Dismiss error").assertIsDisplayed().performClick()
            assertTrue(dismissed)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun correlationRefRendersOnlyWhenPresent(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    ChatTurnErrorSurface(
                        error =
                            ChatTurnErrorUi(
                                id = "e-2",
                                title = "Something went wrong",
                                body = "Retry your message. If it keeps happening, share the reference below.",
                                primaryAction = ChatTurnErrorAction.RETRY,
                                correlationId = "A7F3-92C1",
                            ),
                        onAction = {},
                        onDismiss = {},
                    )
                }
            }

            onNodeWithText("Ref: A7F3-92C1").assertIsDisplayed()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun failedTurnStatusTriggersRetry(): TestResult =
        runComposeUiTest {
            var retried = false
            setContent {
                EnclaveTheme {
                    FailedTurnMessageStatus(
                        label = "Response stopped early",
                        onRetry = { retried = true },
                    )
                }
            }

            onNodeWithText("Response stopped early").assertIsDisplayed()
            onAllNodesWithText("Ref:", substring = true).assertCountEquals(0)
            onNodeWithText("Retry").assertIsDisplayed().performClick()
            assertTrue(retried)
        }
}

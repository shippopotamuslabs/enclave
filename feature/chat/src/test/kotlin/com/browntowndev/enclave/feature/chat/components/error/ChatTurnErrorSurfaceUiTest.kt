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
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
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
    fun actionClickInvokesCallback(): TestResult =
        runComposeUiTest {
            var clickedAction: ChatTurnErrorAction? = null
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
                        onDismiss = {},
                    )
                }
            }

            onNodeWithText("Open Settings").assertIsDisplayed().performClick()
            assertEquals(ChatTurnErrorAction.OPEN_SETTINGS, clickedAction)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun dismissClickInvokesCallback(): TestResult =
        runComposeUiTest {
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
                        onAction = {},
                        onDismiss = { dismissed = true },
                    )
                }
            }

            onNodeWithContentDescription("Dismiss error").assertIsDisplayed().performClick()
            assertTrue(dismissed)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun nullPrimaryActionHidesActionButton(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    ChatTurnErrorSurface(
                        error =
                            ChatTurnErrorUi(
                                id = "e-no-action",
                                title = "This model is unavailable",
                                body = "Try again later.",
                                primaryAction = null,
                            ),
                        onAction = {},
                        onDismiss = {},
                    )
                }
            }

            onAllNodesWithText("Retry").assertCountEquals(0)
            onAllNodesWithText("Open Settings").assertCountEquals(0)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun correlationReferenceRendersWhenNonBlank(): TestResult =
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

            onNodeWithText("Reference: A7F3-92C1").assertIsDisplayed()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun correlationReferenceOmittedWhenNullOrBlank(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    ChatTurnErrorSurface(
                        error =
                            ChatTurnErrorUi(
                                id = "e-null",
                                title = "Something went wrong",
                                body = "Retry your message.",
                                primaryAction = ChatTurnErrorAction.RETRY,
                                correlationId = null,
                            ),
                        onAction = {},
                        onDismiss = {},
                    )
                    ChatTurnErrorSurface(
                        error =
                            ChatTurnErrorUi(
                                id = "e-blank",
                                title = "Something went wrong",
                                body = "Retry your message.",
                                primaryAction = ChatTurnErrorAction.RETRY,
                                correlationId = "   ",
                            ),
                        onAction = {},
                        onDismiss = {},
                    )
                }
            }

            onAllNodesWithText("Reference:", substring = true).assertCountEquals(0)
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
            onNodeWithText("Retry").assertIsDisplayed().performClick()
            assertTrue(retried)
        }
}

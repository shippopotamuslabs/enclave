package com.browntowndev.enclave.feature.chat

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.InvocationInterceptor
import org.junit.jupiter.api.extension.ReflectiveInvocationContext
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.junit.jupiter.RobolectricExtension
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicInteger

/** Bridges the JUnit 4 [AndroidComposeTestRule] into Jupiter via its `apply` statement. */
class ComposeRuleExtension : InvocationInterceptor {
    val rule = createComposeRule()

    override fun interceptTestMethod(
        invocation: InvocationInterceptor.Invocation<Void?>,
        invocationContext: ReflectiveInvocationContext<Method>,
        extensionContext: ExtensionContext,
    ) {
        val method = invocationContext.executable
        val description = Description.createTestDescription(extensionContext.requiredTestClass.name, method.name)
        val statement = object : Statement() { override fun evaluate() { invocation.proceed() } }
        rule.apply(statement, description).evaluate()
    }
}

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ChatTopBarMenuTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `TEL_004 chat top bar overflow menu preserves new chat behavior and adds chat stats`() {
        val newChatCount = AtomicInteger(0)
        val chatStatsCount = AtomicInteger(0)

        composeExtension.rule.setContent {
            EnclaveTheme {
                ChatTopBar(
                    onMenuClick = {},
                    onNewChatClick = { newChatCount.incrementAndGet() },
                    onViewChatStatsClick = { chatStatsCount.incrementAndGet() },
                )
            }
        }

        composeExtension.rule.onNodeWithContentDescription("Chat options").performClick()
        composeExtension.rule.onNodeWithText("New chat").assertExists()
        composeExtension.rule.onNodeWithText("View chat stats").assertExists()
        composeExtension.rule.onNodeWithText("Coding environment").assertDoesNotExist()
        composeExtension.rule.onNodeWithText("New chat").performClick()
        assertEquals(1, newChatCount.get())

        composeExtension.rule.onNodeWithContentDescription("Chat options").performClick()
        composeExtension.rule.onNodeWithText("View chat stats").performClick()
        assertEquals(1, chatStatsCount.get())
    }

    @Test
    fun `coding environment overflow entry displays active environment and triggers callback`() {
        val codingEnvClicks = AtomicInteger(0)

        composeExtension.rule.setContent {
            EnclaveTheme {
                ChatTopBar(
                    onMenuClick = {},
                    onNewChatClick = {},
                    codingEnvironmentMenu =
                        CodingEnvironmentMenuUi(
                            activeEnvironment = "node-typescript",
                            enabled = true,
                        ),
                    onCodingEnvironmentClick = { codingEnvClicks.incrementAndGet() },
                )
            }
        }

        composeExtension.rule.onNodeWithContentDescription("Chat options").performClick()
        composeExtension.rule.onNodeWithText("Coding environment").assertExists()
        composeExtension.rule.onNodeWithText("node-typescript").assertExists()
        composeExtension.rule.onNodeWithText("Coding environment").performClick()
        assertEquals(1, codingEnvClicks.get())
    }

    @Test
    fun `coding environment overflow entry is disabled while session is active`() {
        val codingEnvClicks = AtomicInteger(0)

        composeExtension.rule.setContent {
            EnclaveTheme {
                ChatTopBar(
                    onMenuClick = {},
                    onNewChatClick = {},
                    codingEnvironmentMenu =
                        CodingEnvironmentMenuUi(
                            activeEnvironment = "node-typescript",
                            enabled = false,
                        ),
                    onCodingEnvironmentClick = { codingEnvClicks.incrementAndGet() },
                )
            }
        }

        composeExtension.rule.onNodeWithContentDescription("Chat options").performClick()
        composeExtension.rule.onNodeWithText("Coding environment").assertIsNotEnabled()
        composeExtension.rule.onNodeWithText("node-typescript").assertExists()
        assertEquals(0, codingEnvClicks.get())
    }
}

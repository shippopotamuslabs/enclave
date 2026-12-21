package com.browntowndev.enclave.feature.history

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.InvocationInterceptor
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.extension.ReflectiveInvocationContext
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.junit.jupiter.RobolectricExtension
import java.lang.reflect.Method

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
class DeleteConfirmationDialogTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun dialog_displaysCorrectText() {
        composeExtension.rule.setContent {
            EnclaveTheme {
                DeleteConfirmationDialog(
                    onConfirm = {},
                    onDismiss = {},
                )
            }
        }

        composeExtension.rule.onNodeWithText("Delete Chat?").assertIsDisplayed()
        composeExtension.rule.onNodeWithText("This chat will be permanently deleted. This action cannot be undone.").assertIsDisplayed()
        composeExtension.rule.onNodeWithText("Delete").assertIsDisplayed()
        composeExtension.rule.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun dialog_confirmClick_triggersOnConfirm() {
        var confirmClicked = false
        composeExtension.rule.setContent {
            EnclaveTheme {
                DeleteConfirmationDialog(
                    onConfirm = { confirmClicked = true },
                    onDismiss = {},
                )
            }
        }

        composeExtension.rule.onNodeWithText("Delete").performClick()
        assert(confirmClicked)
    }

    @Test
    fun dialog_dismissClick_triggersOnDismiss() {
        var dismissClicked = false
        composeExtension.rule.setContent {
            EnclaveTheme {
                DeleteConfirmationDialog(
                    onConfirm = {},
                    onDismiss = { dismissClicked = true },
                )
            }
        }

        composeExtension.rule.onNodeWithText("Cancel").performClick()
        assert(dismissClicked)
    }
}

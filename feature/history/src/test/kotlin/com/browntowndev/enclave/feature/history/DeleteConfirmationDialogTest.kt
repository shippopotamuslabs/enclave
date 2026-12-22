package com.browntowndev.enclave.feature.history

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class DeleteConfirmationDialogTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun dialog_displaysCorrectText() {
        composeExtension.setContent {
            EnclaveTheme {
                DeleteConfirmationDialog(
                    onConfirm = {},
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Delete Chat?").assertIsDisplayed()
        composeExtension.onNodeWithText("This chat will be permanently deleted. This action cannot be undone.").assertIsDisplayed()
        composeExtension.onNodeWithText("Delete").assertIsDisplayed()
        composeExtension.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun dialog_confirmClick_triggersOnConfirm() {
        var confirmClicked = false
        composeExtension.setContent {
            EnclaveTheme {
                DeleteConfirmationDialog(
                    onConfirm = { confirmClicked = true },
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Delete").performClick()
        assert(confirmClicked)
    }

    @Test
    fun dialog_dismissClick_triggersOnDismiss() {
        var dismissClicked = false
        composeExtension.setContent {
            EnclaveTheme {
                DeleteConfirmationDialog(
                    onConfirm = {},
                    onDismiss = { dismissClicked = true },
                )
            }
        }

        composeExtension.onNodeWithText("Cancel").performClick()
        assert(dismissClicked)
    }
}

package com.browntowndev.enclave.core.ui.component.sheet

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class CustomAnimationPromptPaneTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun pane_rendersNeoPromptFieldAndActions() {
        composeExtension.setContent {
            EnclaveTheme(darkTheme = true) {
                CustomAnimationPromptPane(onSend = {})
            }
        }

        composeExtension.onNodeWithTag(CUSTOM_ANIMATION_PROMPT_PANE_TAG).assertIsDisplayed()
        composeExtension.onNodeWithTag(CUSTOM_ANIMATION_PROMPT_FIELD_TAG).assertIsDisplayed()
        composeExtension.onNodeWithText("What should the animation do?").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Send animation prompt").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Expand").assertIsDisplayed()
    }
}

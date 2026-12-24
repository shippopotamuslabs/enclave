package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class EnabledProviderPickerTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private val labs = listOf("anthropic", "openai", "google")

    @Test
    fun searchFiltersLabsAndTapSelectsLab() {
        val selectedLabs = mutableListOf<String?>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledProviderPickerContent(
                    labs = labs,
                    selectedLab = null,
                    onSelect = { selectedLabs.add(it) },
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNode(hasSetTextAction()).performTextInput("anth")

        composeExtension.onNodeWithText("anthropic").assertIsDisplayed()
        composeExtension.onNodeWithText("openai").assertDoesNotExist()

        composeExtension.onNodeWithText("anthropic").performClick()

        assertEquals(listOf("anthropic"), selectedLabs)
    }

    @Test
    fun tapAllProvidersSelectsNull() {
        val selectedLabs = mutableListOf<String?>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledProviderPickerContent(
                    labs = labs,
                    selectedLab = null,
                    onSelect = { selectedLabs.add(it) },
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("All providers").assertIsDisplayed().performClick()

        assertEquals(listOf<String?>(null), selectedLabs)
    }
}

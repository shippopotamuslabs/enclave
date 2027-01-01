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
    fun searchFiltersLabsAndTapTogglesLab() {
        val toggled = mutableListOf<String>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledProviderPickerContent(
                    selection =
                        ProviderLabSelection(
                            labs = labs,
                            selectedLabs = labs.toSet(),
                            onToggleLab = { toggled.add(it) },
                            onSelectAllLabs = {},
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNode(hasSetTextAction()).performTextInput("anth")

        composeExtension.onNodeWithText("anthropic").assertIsDisplayed()
        composeExtension.onNodeWithText("openai").assertDoesNotExist()

        composeExtension.onNodeWithText("anthropic").performClick()

        assertEquals(listOf("anthropic"), toggled)
    }

    @Test
    fun tapSelectAllFromPartialSelectsAll() {
        val selectAllCalls = mutableListOf<Boolean>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledProviderPickerContent(
                    selection =
                        ProviderLabSelection(
                            labs = labs,
                            selectedLabs = setOf("anthropic"),
                            onToggleLab = {},
                            onSelectAllLabs = { selectAllCalls.add(it) },
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Select all").assertIsDisplayed().performClick()

        assertEquals(listOf(true), selectAllCalls)
    }

    @Test
    fun tapSelectAllFromAllSelectedClearsAll() {
        val selectAllCalls = mutableListOf<Boolean>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledProviderPickerContent(
                    selection =
                        ProviderLabSelection(
                            labs = labs,
                            selectedLabs = labs.toSet(),
                            onToggleLab = {},
                            onSelectAllLabs = { selectAllCalls.add(it) },
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Select all").assertIsDisplayed().performClick()

        assertEquals(listOf(false), selectAllCalls)
    }
}

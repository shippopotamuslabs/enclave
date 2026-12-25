package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
class EnabledModelsSortSheetTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun tapUnselectedFieldSelectsItsDefaultOption() {
        val selectedOptions = mutableListOf<EnabledModelsSortOptionUi>()
        val flippedOptions = mutableListOf<EnabledModelsSortOptionUi>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledModelsSortContent(
                    sortOption = EnabledModelsSortOptionUi.NAME_ASCENDING,
                    onSelect = { selectedOptions.add(it) },
                    onFlipDirection = { flippedOptions.add(it) },
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Price").assertIsDisplayed().performClick()

        assertEquals(
            listOf(EnabledModelsSortOptionUi.PRICE_ASCENDING),
            selectedOptions,
        )
        assertEquals(emptyList<EnabledModelsSortOptionUi>(), flippedOptions)
    }

    @Test
    fun tapSelectedRowFlipsDirection() {
        val selectedOptions = mutableListOf<EnabledModelsSortOptionUi>()
        val flippedOptions = mutableListOf<EnabledModelsSortOptionUi>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledModelsSortContent(
                    sortOption = EnabledModelsSortOptionUi.NAME_ASCENDING,
                    onSelect = { selectedOptions.add(it) },
                    onFlipDirection = { flippedOptions.add(it) },
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Name").assertIsDisplayed().performClick()

        assertEquals(
            listOf(EnabledModelsSortOptionUi.NAME_DESCENDING),
            flippedOptions,
        )
        assertEquals(emptyList<EnabledModelsSortOptionUi>(), selectedOptions)
    }

    @Test
    fun tapSelectedRowArrowFlipsDirection() {
        val selectedOptions = mutableListOf<EnabledModelsSortOptionUi>()
        val flippedOptions = mutableListOf<EnabledModelsSortOptionUi>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledModelsSortContent(
                    sortOption = EnabledModelsSortOptionUi.NAME_ASCENDING,
                    onSelect = { selectedOptions.add(it) },
                    onFlipDirection = { flippedOptions.add(it) },
                    onDismiss = {},
                )
            }
        }

        // Rows in order: Name (selected, Ascending), Price (Ascending),
        // Context (Descending) — assert that state first, then tap the
        // selected row's arrow.
        composeExtension.onAllNodesWithContentDescription("Ascending").assertCountEquals(2)
        composeExtension.onAllNodesWithContentDescription("Descending").assertCountEquals(1)
        composeExtension.onAllNodesWithContentDescription("Ascending")[0].performClick()

        assertEquals(
            listOf(EnabledModelsSortOptionUi.NAME_DESCENDING),
            flippedOptions,
        )
        assertEquals(emptyList<EnabledModelsSortOptionUi>(), selectedOptions)
    }
}

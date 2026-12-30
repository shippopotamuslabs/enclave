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
                    sourceTab = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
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
                    sourceTab = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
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
                    sourceTab = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
                    onSelect = { selectedOptions.add(it) },
                    onFlipDirection = { flippedOptions.add(it) },
                    onDismiss = {},
                )
            }
        }

        // Only the selected field (Name) carries the direction arrow.
        composeExtension.onAllNodesWithContentDescription("Ascending").assertCountEquals(1)
        composeExtension.onAllNodesWithContentDescription("Descending").assertCountEquals(0)
        composeExtension.onAllNodesWithContentDescription("Ascending")[0].performClick()

        assertEquals(
            listOf(EnabledModelsSortOptionUi.NAME_DESCENDING),
            flippedOptions,
        )
        assertEquals(emptyList<EnabledModelsSortOptionUi>(), selectedOptions)
    }

    @Test
    fun mediaSortSheetShowsNameAndCategoryOnlyWithFooterNote() {
        val selectedOptions = mutableListOf<EnabledModelsSortOptionUi>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledModelsSortContent(
                    sortOption = EnabledModelsSortOptionUi.NAME_ASCENDING,
                    sourceTab = EnabledModelsSourceTabUi.MEDIA,
                    onSelect = { selectedOptions.add(it) },
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Name").assertIsDisplayed()
        composeExtension.onNodeWithText("Category").assertIsDisplayed().performClick()
        composeExtension.onNodeWithText(ENABLED_MODELS_SORT_FOOTER_NOTE).assertIsDisplayed()
        assertEquals(listOf(EnabledModelsSortOptionUi.CATEGORY_ASCENDING), selectedOptions)
    }
}

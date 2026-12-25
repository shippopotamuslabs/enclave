package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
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
    fun tapSortOptionSelectsIt() {
        val selectedOptions = mutableListOf<EnabledModelsSortOptionUi>()
        composeExtension.setContent {
            EnclaveTheme {
                EnabledModelsSortContent(
                    sortOption = EnabledModelsSortOptionUi.NAME_ASCENDING,
                    onSelect = { selectedOptions.add(it) },
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Price descending").assertIsDisplayed().performClick()

        assertEquals(
            listOf(EnabledModelsSortOptionUi.PRICE_DESCENDING),
            selectedOptions,
        )
    }
}

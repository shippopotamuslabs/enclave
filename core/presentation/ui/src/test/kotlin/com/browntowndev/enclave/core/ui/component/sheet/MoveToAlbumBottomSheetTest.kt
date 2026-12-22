package com.browntowndev.enclave.core.ui.component.sheet

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.core.ui.model.AlbumSelectionItem
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class MoveToAlbumBottomSheetTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun sheetShowsNeoHeaderCreateButtonAndAlbumRows() {
        composeExtension.setContent {
            EnclaveTheme {
                MoveToAlbumBottomSheet(
                    albums =
                        listOf(
                            AlbumSelectionItem(
                                id = "album-1",
                                name = "Vacation",
                                itemCount = 3,
                                coverUri = null,
                                coverMediaType = null,
                            ),
                        ),
                    onDismiss = {},
                    onMoveToAlbum = {},
                    onAddAlbum = {},
                )
            }
        }

        composeExtension.onNodeWithText("Save to Album").assertIsDisplayed()
        composeExtension.onNodeWithText("Create New Album").assertIsDisplayed()
        composeExtension.onNodeWithText("EXISTING ALBUMS").assertIsDisplayed()
        composeExtension.onNodeWithText("Vacation").assertIsDisplayed()
        composeExtension.onNodeWithText("3 items").assertIsDisplayed()
    }
}
